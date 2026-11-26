package com.nectar.controllers;

import com.nectar.services.AuthService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AiControllerTest {

    @Test
    void requiresAuthenticationForAllAiEndpoints() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/ai", new AiController(new AuthService(null), null, null));
        server.start();

        try {
            HttpClient client = HttpClient.newHttpClient();
            for (String path : List.of(
                    "/api/ai/market-intelligence",
                    "/api/ai/predictions",
                    "/api/ai/fraud-assessments",
                    "/api/ai/bot-recommendations"
            )) {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path))
                        .GET()
                        .build();

                HttpResponse<String> response = client.send(
                        request, HttpResponse.BodyHandlers.ofString());

                assertEquals(401, response.statusCode(), path);
            }
        } finally {
            server.stop(0);
        }
    }
}
