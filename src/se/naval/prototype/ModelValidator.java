package se.naval.prototype;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Validates incoming third-party .zip packages against Naval SE requirements:
 * - Max file size (20 MB)
 * - Required files: model.glb and manifest.json
 * - Valid manifest.json schema (name, version, lanterns with x/y/z coordinates)
 * - Valid glTF 2.0 binary header & triangle budget
 * - Optional IR-texture reference check
 */
public final class ModelValidator {

    public static final long MAX_ZIP_BYTES = 20L * 1024 * 1024; // 20 MB
    public static final long MAX_TRIANGLES = 100_000L;

    public record ValidatedPackage(
            String name,
            String version,
            long triangleCount,
            int lanternCount,
            byte[] glbBytes,
            byte[] manifestBytes
    ) {}

    public record ValidationResult(boolean valid, List<String> errors, ValidatedPackage pkg) {}

    public static ValidationResult validate(byte[] zipBytes) {
        List<String> errors = new ArrayList<>();

        if (zipBytes == null || zipBytes.length == 0) {
            errors.add("Ingen fil bifogades.");
            return new ValidationResult(false, errors, null);
        }
        if (zipBytes.length > MAX_ZIP_BYTES) {
            errors.add("Zip-filen är för stor (" + (zipBytes.length / (1024 * 1024)) + " MB). Maxgräns är 20 MB.");
            return new ValidationResult(false, errors, null);
        }

        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            long totalUncompressed = 0;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String fileName = normalizeName(entry.getName());
                if (fileName.contains("..")) {
                    errors.add("Ogiltig sökväg i zip-filen: " + entry.getName());
                    continue;
                }
                byte[] content = zis.readAllBytes();
                totalUncompressed += content.length;
                if (totalUncompressed > MAX_ZIP_BYTES * 2) {
                    errors.add("Uppackad storlek överskrider tillåten gräns.");
                    return new ValidationResult(false, errors, null);
                }
                files.put(fileName, content);
            }
        } catch (IOException e) {
            errors.add("Kunde inte läsa zip-filen: " + e.getMessage());
            return new ValidationResult(false, errors, null);
        }

        byte[] glbBytes = files.get("model.glb");
        byte[] manifestBytes = files.get("manifest.json");

        if (glbBytes == null) {
            errors.add("Saknar obligatorisk fil: model.glb");
        }
        if (manifestBytes == null) {
            errors.add("Saknar obligatorisk fil: manifest.json");
        }

        if (!errors.isEmpty()) {
            return new ValidationResult(false, errors, null);
        }

        // 1. Validate manifest.json
        Map<String, Object> manifest = null;
        try {
            String manifestText = new String(manifestBytes, StandardCharsets.UTF_8);
            manifest = SimpleJson.parseObject(manifestText);
        } catch (Exception e) {
            errors.add("manifest.json är inte giltig JSON: " + e.getMessage());
        }

        String name = null;
        String version = null;
        int lanternCount = 0;

        if (manifest != null) {
            name = asNonEmptyString(manifest.get("name"));
            if (name == null) {
                errors.add("manifest.json saknar ett giltigt 'name'-fält.");
            }

            version = asNonEmptyString(manifest.get("version"));
            if (version == null) {
                errors.add("manifest.json saknar ett giltigt 'version'-fält (t.ex. \"1.0.0\").");
            }

            Object lanternsObj = manifest.get("lanterns");
            if (!(lanternsObj instanceof List<?> lanterns)) {
                errors.add("manifest.json måste innehålla en 'lanterns'-lista (kan vara tom []).");
            } else {
                lanternCount = lanterns.size();
                for (int i = 0; i < lanterns.size(); i++) {
                    validateLantern(lanterns.get(i), i, errors);
                }
            }
        }

        // 2. Validate model.glb
        long triangleCount = 0;
        try {
            GlbInspector.GlbInfo glbInfo = GlbInspector.inspect(glbBytes);
            triangleCount = glbInfo.triangleCount();
            if (glbInfo.meshCount() == 0) {
                errors.add("model.glb innehåller inga 3D-meshes.");
            }
            if (triangleCount > MAX_TRIANGLES) {
                errors.add("model.glb har för många polygoner (" + triangleCount + " trianglar, max " + MAX_TRIANGLES + ").");
            }
        } catch (Exception e) {
            errors.add("Fel i model.glb: " + e.getMessage());
        }

        if (!errors.isEmpty()) {
            return new ValidationResult(false, errors, null);
        }

        ValidatedPackage pkg = new ValidatedPackage(
                name,
                version,
                triangleCount,
                lanternCount,
                glbBytes,
                manifestBytes
        );
        return new ValidationResult(true, List.of(), pkg);
    }

    private static void validateLantern(Object item, int index, List<String> errors) {
        if (!(item instanceof Map<?, ?> map)) {
            errors.add("lanterns[" + index + "] måste vara ett JSON-objekt.");
            return;
        }
        if (asNonEmptyString(map.get("name")) == null) {
            errors.add("lanterns[" + index + "] saknar 'name' (t.ex. \"port\", \"starboard\").");
        }
        if (!(map.get("x") instanceof Number) || !(map.get("y") instanceof Number) || !(map.get("z") instanceof Number)) {
            errors.add("lanterns[" + index + "] måste ha numeriska koordinater 'x', 'y' och 'z'.");
        }
    }

    private static String asNonEmptyString(Object obj) {
        if (obj instanceof String s && !s.isBlank()) {
            return s.trim();
        }
        return null;
    }

    private static String normalizeName(String raw) {
        String s = raw.replace('\\', '/');
        while (s.startsWith("./")) s = s.substring(2);
        int lastSlash = s.lastIndexOf('/');
        return lastSlash >= 0 ? s.substring(lastSlash + 1) : s;
    }
}
