package com.nectar.controllers;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;

public final class StaticFileController implements HttpHandler {

    private static final Map<String, String> MIME_TYPES = Map.of(
            "html", "text/html; charset=UTF-8",
            "css", "text/css; charset=UTF-8",
            "js", "application/javascript; charset=UTF-8",
            "json", "application/json; charset=UTF-8",
            "png", "image/png",
            "svg", "image/svg+xml",
            "ico", "image/x-icon"
    );

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();

        if (path == null || path.equals("/") || path.isBlank()) {
            path = "/index.html";
        }

        // Prevent directory traversal
        if (path.contains("..")) {
            sendError(exchange, 403, "Forbidden");
            return;
        }

        String resourcePath = "static" + path;
        ClassLoader classLoader = getClass().getClassLoader();

        try (InputStream input = classLoader.getResourceAsStream(resourcePath)) {
            if (input == null) {
                // SPA fallback: if not an asset file with extension, serve index.html
                if (!path.contains(".")) {
                    try (InputStream indexInput = classLoader.getResourceAsStream("static/index.html")) {
                        if (indexInput != null) {
                            serveStream(exchange, indexInput, "text/html; charset=UTF-8");
                            return;
                        }
                    }
                }
                sendError(exchange, 404, "File Not Found: " + path);
                return;
            }

            String ext = "";
            int dotIdx = path.lastIndexOf('.');
            if (dotIdx > 0 && dotIdx < path.length() - 1) {
                ext = path.substring(dotIdx + 1).toLowerCase();
            }

            String mimeType = MIME_TYPES.getOrDefault(ext, "application/octet-stream");
            serveStream(exchange, input, mimeType);
        }
    }

    private void serveStream(HttpExchange exchange, InputStream input, String mimeType) throws IOException {
        byte[] bytes = input.readAllBytes();
        exchange.getResponseHeaders().set("Content-Type", mimeType);
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, bytes.length);

        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private void sendError(HttpExchange exchange, int status, String message) throws IOException {
        byte[] bytes = message.getBytes();
        exchange.getResponseHeaders().set("Content-Type", "text/plain");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
