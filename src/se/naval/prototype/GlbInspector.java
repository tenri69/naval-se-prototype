package se.naval.prototype;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Reads the binary header and JSON chunk of a .glb (glTF 2.0) file
 * to verify format validity and count triangles without loading full geometry.
 */
public final class GlbInspector {

    private static final int GLB_MAGIC = 0x46546C67; // "glTF"
    private static final int JSON_CHUNK_TYPE = 0x4E4F534A; // "JSON"

    public record GlbInfo(int version, int meshCount, long triangleCount) {}

    public static GlbInfo inspect(byte[] bytes) {
        if (bytes == null || bytes.length < 20) {
            throw new IllegalArgumentException("model.glb är för liten för att vara en giltig GLB-fil.");
        }

        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int magic = buf.getInt();
        int version = buf.getInt();
        int totalLength = buf.getInt();

        if (magic != GLB_MAGIC) {
            throw new IllegalArgumentException("model.glb saknar giltig glTF-header (magic bytes stämmer inte).");
        }
        if (version != 2) {
            throw new IllegalArgumentException("Endast glTF 2.0 stöds (hittade version " + version + ").");
        }
        if (totalLength != bytes.length) {
            throw new IllegalArgumentException(
                    "model.glb filstorlek (" + bytes.length + ") matchar inte GLB-headerns längd (" + totalLength + ").");
        }

        int chunkLength = buf.getInt();
        int chunkType = buf.getInt();
        if (chunkType != JSON_CHUNK_TYPE) {
            throw new IllegalArgumentException("Första chunken i model.glb måste vara JSON.");
        }
        if (chunkLength <= 0 || 20 + chunkLength > bytes.length) {
            throw new IllegalArgumentException("Ogiltig JSON-chunk-längd i model.glb.");
        }

        String jsonText = new String(bytes, 20, chunkLength, StandardCharsets.UTF_8).trim();
        Map<String, Object> root = SimpleJson.parseObject(jsonText);

        List<?> accessors = asList(root.get("accessors"));
        List<?> meshes = asList(root.get("meshes"));

        long triangles = 0;
        for (Object meshObj : meshes) {
            if (!(meshObj instanceof Map<?, ?> mesh)) continue;
            List<?> primitives = asList(mesh.get("primitives"));
            for (Object primObj : primitives) {
                if (!(primObj instanceof Map<?, ?> prim)) continue;
                triangles += countPrimitiveTriangles(prim, accessors);
            }
        }

        return new GlbInfo(version, meshes.size(), triangles);
    }

    private static long countPrimitiveTriangles(Map<?, ?> prim, List<?> accessors) {
        Object modeObj = prim.get("mode");
        int mode = modeObj instanceof Number n ? n.intValue() : 4; // 4 = TRIANGLES (default in glTF)
        if (mode != 4) {
            return 0;
        }

        Object indicesObj = prim.get("indices");
        if (indicesObj instanceof Number n) {
            long count = getAccessorCount(accessors, n.intValue());
            return count / 3;
        }

        Object attrsObj = prim.get("attributes");
        if (attrsObj instanceof Map<?, ?> attrs) {
            Object posObj = attrs.get("POSITION");
            if (posObj instanceof Number n) {
                long count = getAccessorCount(accessors, n.intValue());
                return count / 3;
            }
        }
        return 0;
    }

    private static long getAccessorCount(List<?> accessors, int index) {
        if (index < 0 || index >= accessors.size()) return 0;
        Object accObj = accessors.get(index);
        if (accObj instanceof Map<?, ?> acc && acc.get("count") instanceof Number n) {
            return n.longValue();
        }
        return 0;
    }

    private static List<?> asList(Object obj) {
        return obj instanceof List<?> list ? list : List.of();
    }
}
