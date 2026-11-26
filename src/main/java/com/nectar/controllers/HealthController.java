
package com.nectar.controllers;

import com.nectar.config.AppConfig;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class HealthController implements HttpHandler {

    @Override
    public void handle(HttpExchange exchange) throws IOException {

        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set(
                    "Allow",
                    "GET"
            );

            exchange.sendResponseHeaders(405, -1);
            exchange.close();
            return;
        }

        String response = """
                {
                    "success": true,
                    "application": "%s",
                    "version": "%s",
                    "status": "UP"
                }
                """.formatted(
                AppConfig.getAppName(),
                AppConfig.getAppVersion()
        );

        byte[] responseBytes = response.getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json; charset=UTF-8"
        );

        exchange.getResponseHeaders().set(
                "Cache-Control",
                "no-store"
        );

        exchange.sendResponseHeaders(200, responseBytes.length);

        try (var output = exchange.getResponseBody()) {
            output.write(responseBytes);
        }
    }
}
