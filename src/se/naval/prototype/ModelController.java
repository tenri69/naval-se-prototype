package se.naval.prototype;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * REST endpoints for third-party model upload, validation, listing, and runtime download:
 * - POST /models                (accepts .zip bytes, validates, returns 201 or 400 with error list)
 * - GET  /models                (lists approved models)
 * - GET  /models/{id}           (returns metadata + manifest)
 * - GET  /models/{id}/model.glb (downloads binary glTF model)
 * - GET  /models/{id}/manifest.json (downloads manifest.json)
 */
public final class ModelController implements HttpHandler {

    private final ModelStore store;

    public ModelController(ModelStore store) {
        this.store = store;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        addCorsHeaders(exchange);
        String method = exchange.getRequestMethod();
        if ("OPTIONS".equalsIgnoreCase(method)) {
            exchange.sendResponseHeaders(204, -1);
            return;
        }

        String path = exchange.getRequestURI().getPath();
        try {
            if ("/models".equals(path) || "/models/".equals(path)) {
                if ("POST".equalsIgnoreCase(method)) {
                    handleUpload(exchange);
                } else if ("GET".equalsIgnoreCase(method)) {
                    handleList(exchange);
                } else {
                    sendJson(exchange, 405, Map.of("error", "Method not allowed"));
                }
                return;
            }

            if (path.startsWith("/models/") && "GET".equalsIgnoreCase(method)) {
                String rest = path.substring("/models/".length());
                String[] parts = rest.split("/", 2);
                String id = parts[0];
                ModelStore.ModelRecord record = store.get(id);
                if (record == null) {
                    sendJson(exchange, 404, Map.of("error", "Modellen hittades inte: " + id));
                    return;
                }

                if (parts.length == 1 || parts[1].isEmpty()) {
                    handleGetDetails(exchange, record);
                } else if ("model.glb".equals(parts[1])) {
                    sendBinary(exchange, 200, "model/gltf-binary", store.readModelFile(id, "model.glb"));
                } else if ("manifest.json".equals(parts[1])) {
                    sendBinary(exchange, 200, "application/json; charset=utf-8", store.readModelFile(id, "manifest.json"));
                } else {
                    byte[] extra = store.readModelFile(id, parts[1]);
                    if (extra != null) {
                        sendBinary(exchange, 200, "application/octet-stream", extra);
                    } else {
                        sendJson(exchange, 404, Map.of("error", "Filen hittades inte."));
                    }
                }
                return;
            }

            sendJson(exchange, 404, Map.of("error", "Endpoint hittades inte."));
        } catch (Exception e) {
            sendJson(exchange, 500, Map.of("error", "Internt serverfel: " + e.getMessage()));
        }
    }

    private void handleUpload(HttpExchange exchange) throws IOException {
        byte[] zipBytes = exchange.getRequestBody().readAllBytes();
        ModelValidator.ValidationResult result = ModelValidator.validate(zipBytes);

        if (!result.valid()) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("status", "rejected");
            body.put("message", "Modellen uppfyller inte kravspecifikationen.");
            body.put("errors", result.errors());
            sendJson(exchange, 400, body);
            return;
        }

        ModelStore.ModelRecord saved = store.save(result.pkg());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "approved");
        body.put("message", "Modellen godkändes och är redo för körtidsinläsning.");
        body.put("model", saved.toSummaryMap());
        sendJson(exchange, 201, body);
    }

    private void handleList(HttpExchange exchange) throws IOException {
        List<Map<String, Object>> models = store.listAll().stream()
                .map(ModelStore.ModelRecord::toSummaryMap)
                .toList();
        sendJson(exchange, 200, Map.of("models", models));
    }

    private void handleGetDetails(HttpExchange exchange, ModelStore.ModelRecord record) throws IOException {
        byte[] manifestBytes = store.readModelFile(record.id(), "manifest.json");
        Map<String, Object> manifest = SimpleJson.parseObject(new String(manifestBytes, StandardCharsets.UTF_8));
        Map<String, Object> response = new LinkedHashMap<>(record.toSummaryMap());
        response.put("manifest", manifest);
        sendJson(exchange, 200, response);
    }

    private static void addCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    private static void sendJson(HttpExchange exchange, int status, Object data) throws IOException {
        byte[] bytes = SimpleJson.stringify(data).getBytes(StandardCharsets.UTF_8);
        sendBinary(exchange, status, "application/json; charset=utf-8", bytes);
    }

    private static void sendBinary(HttpExchange exchange, int status, String contentType, byte[] bytes) throws IOException {
        if (bytes == null) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
