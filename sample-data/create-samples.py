#!/usr/bin/env python3
"""
Skapar två testpaket (.zip) för Naval SE-prototypen:
1. corvette-valid.zip  - En giltig lågpolygonal båt (model.glb) + manifest.json + hull_ir.png
2. broken-model.zip    - Ett trasigt paket för att testa 400 Bad Request-validering
"""
import json
import os
import struct
import zipfile

OUT_DIR = os.path.dirname(os.path.abspath(__file__))


def make_box(cx, cy, cz, sx, sy, sz):
    """Returnerar (vertices, indices) för en axelorienterad låda."""
    hx, hy, hz = sx / 2.0, sy / 2.0, sz / 2.0
    # 8 hörn
    verts = [
        (cx - hx, cy - hy, cz - hz),
        (cx + hx, cy - hy, cz - hz),
        (cx + hx, cy + hy, cz - hz),
        (cx - hx, cy + hy, cz - hz),
        (cx - hx, cy - hy, cz + hz),
        (cx + hx, cy - hy, cz + hz),
        (cx + hx, cy + hy, cz + hz),
        (cx - hx, cy + hy, cz + hz),
    ]
    # 12 trianglar (CCW)
    tris = [
        (0, 2, 1), (0, 3, 2),  # back (-Z)
        (4, 5, 6), (4, 6, 7),  # front (+Z)
        (0, 1, 5), (0, 5, 4),  # bottom (-Y)
        (3, 7, 6), (3, 6, 2),  # top (+Y)
        (0, 4, 7), (0, 7, 3),  # left (-X)
        (1, 2, 6), (1, 6, 5),  # right (+X)
    ]
    return verts, tris


def build_boat_glb():
    """Bygger en enkel, giltig glTF 2.0 (.glb) föreställande ett litet örlogsfartyg."""
    parts = [
        make_box(0.0, 0.4, 0.0, 2.2, 0.8, 7.0),   # Skrov
        make_box(0.0, 1.25, -0.5, 1.5, 0.9, 2.4), # Brygga / överbyggnad
        make_box(0.0, 2.3, -0.8, 0.25, 1.4, 0.25) # Mast
    ]

    all_verts = []
    all_indices = []
    for verts, tris in parts:
        offset = len(all_verts)
        all_verts.extend(verts)
        for a, b, c in tris:
            all_indices.extend([a + offset, b + offset, c + offset])

    pos_bytes = b"".join(struct.pack("<3f", *v) for v in all_verts)
    idx_bytes = b"".join(struct.pack("<H", i) for i in all_indices)
    # Pad idx_bytes to 4-byte boundary
    while len(idx_bytes) % 4 != 0:
        idx_bytes += b"\x00"

    bin_chunk = pos_bytes + idx_bytes
    while len(bin_chunk) % 4 != 0:
        bin_chunk += b"\x00"

    xs = [v[0] for v in all_verts]
    ys = [v[1] for v in all_verts]
    zs = [v[2] for v in all_verts]

    gltf = {
        "asset": {"version": "2.0", "generator": "naval-se-prototype"},
        "scene": 0,
        "scenes": [{"nodes": [0]}],
        "nodes": [{"mesh": 0, "name": "CorvetteHull"}],
        "materials": [
            {
                "name": "NavalGrey",
                "pbrMetallicRoughness": {
                    "baseColorFactor": [0.42, 0.48, 0.55, 1.0],
                    "metallicFactor": 0.2,
                    "roughnessFactor": 0.7
                }
            }
        ],
        "meshes": [
            {
                "primitives": [
                    {
                        "attributes": {"POSITION": 0},
                        "indices": 1,
                        "material": 0
                    }
                ]
            }
        ],
        "buffers": [{"byteLength": len(bin_chunk)}],
        "bufferViews": [
            {"buffer": 0, "byteOffset": 0, "byteLength": len(pos_bytes), "target": 34962},
            {"buffer": 0, "byteOffset": len(pos_bytes), "byteLength": len(all_indices) * 2, "target": 34963}
        ],
        "accessors": [
            {
                "bufferView": 0,
                "componentType": 5126,
                "count": len(all_verts),
                "type": "VEC3",
                "min": [min(xs), min(ys), min(zs)],
                "max": [max(xs), max(ys), max(zs)]
            },
            {
                "bufferView": 1,
                "componentType": 5123,
                "count": len(all_indices),
                "type": "SCALAR"
            }
        ]
    }

    json_bytes = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
    while len(json_bytes) % 4 != 0:
        json_bytes += b" "

    total_length = 12 + 8 + len(json_bytes) + 8 + len(bin_chunk)
    header = struct.pack("<III", 0x46546C67, 2, total_length)
    json_header = struct.pack("<II", len(json_bytes), 0x4E4F534A)
    bin_header = struct.pack("<II", len(bin_chunk), 0x004E4942)
    return header + json_header + json_bytes + bin_header + bin_chunk


def main():
    glb_data = build_boat_glb()

    valid_manifest = {
        "name": "Patrullbåt Visby-PoC",
        "version": "1.0.0",
        "lanterns": [
            {"name": "port", "color": "#ff2222", "x": -1.15, "y": 1.3, "z": 0.2},
            {"name": "starboard", "color": "#22ff44", "x": 1.15, "y": 1.3, "z": 0.2},
            {"name": "masthead", "color": "#ffffff", "x": 0.0, "y": 3.05, "z": -0.8},
            {"name": "stern", "color": "#ffdd88", "x": 0.0, "y": 0.9, "z": -3.55}
        ]
    }

    valid_zip_path = os.path.join(OUT_DIR, "corvette-valid.zip")
    with zipfile.ZipFile(valid_zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("model.glb", glb_data)
        zf.writestr("manifest.json", json.dumps(valid_manifest, indent=2))

    broken_manifest = {
        "name": "",
        "lanterns": [{"name": "port", "x": "fel-koordinat", "y": 1.0, "z": 0.0}]
    }
    broken_zip_path = os.path.join(OUT_DIR, "broken-model.zip")
    with zipfile.ZipFile(broken_zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("manifest.json", json.dumps(broken_manifest, indent=2))

    print("Skapade:", valid_zip_path)
    print("Skapade:", broken_zip_path)


if __name__ == "__main__":
    main()
