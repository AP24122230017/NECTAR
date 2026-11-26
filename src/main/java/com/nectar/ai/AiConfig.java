
package com.nectar.ai;

import java.net.URI;
import java.time.Duration;

public final class AiConfig {

    private final String serviceUrl;
    private final String apiKey;
    private final Duration requestTimeout;

    public AiConfig() {

        this.serviceUrl = getEnvironmentValue(
                "NECTAR_AI_SERVICE_URL",
                "http://127.0.0.1:8001"
        );

        this.apiKey = getEnvironmentValue(
                "NECTAR_AI_API_KEY",
                ""
        );

        int timeoutMillis = Integer.parseInt(
                getEnvironmentValue(
                        "NECTAR_AI_TIMEOUT_MS",
                        "3000"
                )
        );

        if (timeoutMillis < 250) {
            throw new IllegalArgumentException(
                    "AI service timeout must be at least 250 milliseconds"
            );
        }

        validateServiceUrl();

        this.requestTimeout = Duration.ofMillis(timeoutMillis);
    }

    private String getEnvironmentValue(
            String key,
            String defaultValue
    ) {
        String value = System.getenv(key);

        if (value == null || value.isBlank()) {
            return defaultValue;
        }

        return value.trim();
    }

    private void validateServiceUrl() {

        try {
            URI uri = URI.create(serviceUrl);

            if (!"http".equalsIgnoreCase(uri.getScheme())
                    && !"https".equalsIgnoreCase(uri.getScheme())) {

                throw new IllegalArgumentException(
                        "AI service URL must use HTTP or HTTPS"
                );
            }

            if (uri.getHost() == null) {
                throw new IllegalArgumentException(
                        "Invalid AI service URL"
                );
            }

        } catch (IllegalArgumentException exception) {

            throw new IllegalArgumentException(
                    "Invalid NECTAR AI service URL",
                    exception
            );
        }
    }

    public String getServiceUrl() {
        return serviceUrl;
    }

    public String getApiKey() {
        return apiKey;
    }

    public Duration getRequestTimeout() {
        return requestTimeout;
    }

    public boolean hasApiKey() {
        return !apiKey.isBlank();
    }
}
