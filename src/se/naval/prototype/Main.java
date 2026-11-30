package se.naval.prototype;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;

/**
 * Entry point for the Naval SE 3D Model Container Microservice prototype.
 * Serves both the REST API (/models) and the simple Three.js test client (/).
 */
public final class Main {

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        Path dataDir = Path.of("data", "models");
        Path webIndex = Path.of("web", "index.html");

        ModelStore store = new ModelStore(dataDir);
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);

        server.createContext("/models", new ModelController(store));
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (!"/".equals(path) && !"/index.html".equals(path)) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            if (!Files.exists(webIndex)) {
                byte[] msg = "web/index.html saknas".getBytes();
                exchange.sendResponseHeaders(404, msg.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(msg);
                }
                return;
            }
            byte[] html = Files.readAllBytes(webIndex);
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, html.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(html);
            }
        });

        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();

        System.out.println("Naval SE Model Service körs på http://localhost:" + port);
        System.out.println("  - Öppna http://localhost:" + port + " i webbläsaren för 3D-klienten");
        System.out.println("  - API: POST /models, GET /models, GET /models/{id}");
    }
}
