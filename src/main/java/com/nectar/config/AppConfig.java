
package com.nectar.config;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public final class AppConfig {

    private static final Properties PROPERTIES = new Properties();

    static {
        try (InputStream input = AppConfig.class
                .getClassLoader()
                .getResourceAsStream("application.properties")) {

            if (input != null) {
                PROPERTIES.load(input);
            } else {
                throw new IllegalStateException(
                        "application.properties not found"
                );
            }

        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private AppConfig() {
    }

    public static String get(String key, String defaultValue) {
        String environmentValue = System.getenv(
                key.toUpperCase().replace('.', '_').replace('-', '_')
        );

        if (environmentValue != null && !environmentValue.isBlank()) {
            return environmentValue;
        }

        return PROPERTIES.getProperty(key, defaultValue);
    }

    public static int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(get(key, String.valueOf(defaultValue)));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public static String getAppName() {
        return get("app.name", "NECTAR");
    }

    public static String getAppVersion() {
        return get("app.version", "1.0.0");
    }

    public static String getServerHost() {
        return get("server.host", "127.0.0.1");
    }

    public static int getServerPort() {
        return getInt("server.port", 8080);
    }

    public static int getWorkerThreads() {
        return getInt("server.worker-threads", 10);
    }
}
