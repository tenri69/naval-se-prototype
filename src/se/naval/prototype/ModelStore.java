package se.naval.prototype;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Simple disk-backed store for validated 3D model packages.
 * Each approved model is stored under data/models/<id>/.
 */
public final class ModelStore {

    public record ModelRecord(
            String id,
            String name,
            String version,
            long triangleCount,
            int lanternCount,
            String uploadedAt
    ) {
        public Map<String, Object> toSummaryMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", id);
            map.put("name", name);
            map.put("version", version);
            map.put("triangleCount", triangleCount);
            map.put("lanternCount", lanternCount);
            map.put("uploadedAt", uploadedAt);
            map.put("glbUrl", "/models/" + id + "/model.glb");
            map.put("manifestUrl", "/models/" + id + "/manifest.json");
            return map;
        }
    }

    private final Path baseDir;
    private final Map<String, ModelRecord> records = new ConcurrentHashMap<>();

    public ModelStore(Path baseDir) throws IOException {
        this.baseDir = baseDir;
        Files.createDirectories(baseDir);
        loadExisting();
    }

    public ModelRecord save(ModelValidator.ValidatedPackage pkg) throws IOException {
        String slug = pkg.name().toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (slug.isEmpty()) slug = "model";
        String id = slug + "-" + UUID.randomUUID().toString().substring(0, 6);

        Path modelDir = baseDir.resolve(id);
        Files.createDirectories(modelDir);

        Files.write(modelDir.resolve("model.glb"), pkg.glbBytes());
        Files.write(modelDir.resolve("manifest.json"), pkg.manifestBytes());

        ModelRecord record = new ModelRecord(
                id,
                pkg.name(),
                pkg.version(),
                pkg.triangleCount(),
                pkg.lanternCount(),
                Instant.now().toString()
        );
        Files.writeString(modelDir.resolve("metadata.json"), SimpleJson.stringify(record.toSummaryMap()), StandardCharsets.UTF_8);
        records.put(id, record);
        return record;
    }

    public List<ModelRecord> listAll() {
        List<ModelRecord> list = new ArrayList<>(records.values());
        list.sort(Comparator.comparing(ModelRecord::uploadedAt).reversed());
        return list;
    }

    public ModelRecord get(String id) {
        return records.get(id);
    }

    public byte[] readModelFile(String id, String fileName) throws IOException {
        if (!records.containsKey(id) || fileName.contains("..") || fileName.contains("/")) {
            return null;
        }
        Path file = baseDir.resolve(id).resolve(fileName);
        if (!Files.exists(file)) {
            return null;
        }
        return Files.readAllBytes(file);
    }

    private void loadExisting() throws IOException {
        try (Stream<Path> dirs = Files.list(baseDir)) {
            for (Path dir : dirs.toList()) {
                if (!Files.isDirectory(dir)) continue;
                Path metaFile = dir.resolve("metadata.json");
                if (!Files.exists(metaFile)) continue;
                try {
                    Map<String, Object> map = SimpleJson.parseObject(Files.readString(metaFile, StandardCharsets.UTF_8));
                    String id = String.valueOf(map.get("id"));
                    ModelRecord rec = new ModelRecord(
                            id,
                            String.valueOf(map.get("name")),
                            String.valueOf(map.get("version")),
                            ((Number) map.get("triangleCount")).longValue(),
                            ((Number) map.get("lanternCount")).intValue(),
                            String.valueOf(map.get("uploadedAt"))
                    );
                    records.put(id, rec);
                } catch (Exception ignored) {
                    // Skip corrupted entries
                }
            }
        }
    }
}
