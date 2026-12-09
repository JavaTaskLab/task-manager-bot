package com.taskmanager.config;

import java.util.Properties;

/** Resolves configuration in this order: process environment, .env, legacy properties, fallback. */
public final class ConfigValues {
    private ConfigValues() { }

    public static String get(Properties properties, String fallback, String... keys) {
        if (keys == null) return fallback;

        // Explicit process environment always has the highest priority.
        for (String key : keys) {
            String value = System.getenv(key);
            if (value != null && !value.isBlank()) return value.trim();
        }

        // Environment-style keys loaded from the project-root .env file come next.
        if (properties != null) {
            for (String key : keys) {
                String value = properties.getProperty(key);
                if (value != null && !value.isBlank()) return value.trim();
            }
        }
        return fallback;
    }
}
