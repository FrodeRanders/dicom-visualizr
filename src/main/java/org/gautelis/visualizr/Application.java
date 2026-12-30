package org.gautelis.visualizr;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.*;
import java.awt.Desktop;
import java.io.*;
import java.net.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import java.nio.file.*;
import java.util.*;

public final class Application {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final String token = UUID.randomUUID().toString();
    private final HttpServer server;
    private Document document;

    Application(Document initial) throws IOException {
        document = initial;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
    }

    URI start() {
        server.start();
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/#" + token);
    }

    void stop() { server.stop(0); }

    public static void main(String[] args) throws Exception {
        Document initial = Document.example();
        boolean browse = true;
        Path output = null;
        for (int i=0; i<args.length; i++) {
            String arg = args[i];
            if (arg.equals("--no-browser")) browse = false;
            else if (arg.equals("--html")) output = Path.of(args[++i]);
            else {
                Path path = Path.of(arg);
                try (var in = Files.newInputStream(path)) {
                    initial = Document.read(path.getFileName().toString(), in);
                }
            }
        }
        if (output != null) {
            Files.writeString(output, snapshot(initial), StandardOpenOption.CREATE_NEW);
            return;
        }
        var app = new Application(initial);
        URI url = app.start();
        System.out.println("Open " + url + "  (Ctrl+C to stop)");
        if (browse && Desktop.isDesktopSupported()) {
            try { Desktop.getDesktop().browse(url); }
            catch (Exception ignored) { System.err.println("Open the URL above in your browser."); }
        }
    }

    private static String asset(String name) throws IOException {
        try (var in = Application.class.getResourceAsStream("/web/assets/app." + name)) {
            if (in == null) throw new IOException("Missing bundled resource " + name);
            return new String(in.readAllBytes(), UTF_8);
        }
    }

    static String snapshot(Document doc) throws IOException {
        String encoded = Base64.getEncoder().encodeToString(JSON.writeValueAsBytes(doc.view));
        return """
                <!doctype html><html lang="en"><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>DICOM Visualizr</title><style>%s</style>
                <div id="app"></div><script type="application/octet-stream" id="snapshot">%s</script>
                <script type="module">%s</script></html>
                """.formatted(asset("css"), encoded, asset("js"));
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var headers = exchange.getResponseHeaders();
            headers.set("Cache-Control", "no-store");
            headers.set("X-Content-Type-Options", "nosniff");
            headers.set("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; object-src 'none'");
            String path = exchange.getRequestURI().getPath();
            if (!("127.0.0.1:" + server.getAddress().getPort()).equals(exchange.getRequestHeaders().getFirst("Host"))) {
                exchange.sendResponseHeaders(403, -1);
            } else if (path.startsWith("/api/")) {
                if (!("Bearer " + token).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                try {
                    byte[] data = JSON.writeValueAsBytes(api(exchange, path));
                    send(exchange, "application/json", data);
                } catch (Exception badRequest) {
                    if (exchange.getResponseCode() == -1) exchange.sendResponseHeaders(400, -1);
                }
            } else {
                if (path.equals("/")) path = "/index.html";
                if (path.equals("/index.html") || path.matches("/assets/[a-zA-Z0-9_-]+[.](js|css)")) {
                    try (var in = Application.class.getResourceAsStream("/web" + path)) {
                        if (in != null) {
                            String type = path.endsWith(".js") ? "text/javascript" :
                                    path.endsWith(".css") ? "text/css" : "text/html";
                            send(exchange, type + "; charset=utf-8", in.readAllBytes());
                            return;
                        }
                    }
                }
                exchange.sendResponseHeaders(404, -1);
            }
        }
    }

    private synchronized Object api(HttpExchange exchange, String path) throws Exception {
        var body = exchange.getRequestBody();
        return switch (exchange.getRequestMethod() + " " + path) {
            case "GET /api/document" -> document.view;
            case "POST /api/example" -> (document = Document.example()).view;
            case "POST /api/open" -> {
                String name = URLDecoder.decode(exchange.getRequestHeaders().getFirst("X-File-Name"),
                        java.nio.charset.StandardCharsets.UTF_8);
                yield (document = Document.read(name, body)).view;
            }
            case "POST /api/query" -> {
                byte[] query = body.readNBytes(8193);
                if (query.length > 8192) throw new IllegalArgumentException();
                yield document.query(new String(query, java.nio.charset.StandardCharsets.UTF_8));
            }
            default -> throw new IllegalArgumentException();
        };
    }

    private static void send(HttpExchange exchange, String type, byte[] bytes) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
