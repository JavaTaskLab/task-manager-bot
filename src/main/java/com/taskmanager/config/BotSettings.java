package com.taskmanager.config;

import java.util.Arrays;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/** Настройки VK-бота из application.properties с переопределением переменными окружения. */
public record BotSettings(Long groupId, String accessToken, Set<Long> adminIds) {
    public static BotSettings from(Properties properties) {
        String group = value(properties, "vk.group.id", "VK_GROUP_ID");
        String token = value(properties, "vk.access.token", "VK_ACCESS_TOKEN");
        String admins = value(properties, "bot.admins", "BOT_ADMINS");
        if (group == null || group.isBlank()) throw new IllegalArgumentException("Не задан VK_GROUP_ID / vk.group.id");
        if (token == null || token.isBlank()) throw new IllegalArgumentException("Не задан VK_ACCESS_TOKEN / vk.access.token");
        long groupId;
        try { groupId = Long.parseLong(group.trim()); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("VK_GROUP_ID должен быть числом"); }
        Set<Long> adminIds = admins == null || admins.isBlank() ? Set.of()
                : Arrays.stream(admins.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).map(Long::parseLong).collect(Collectors.toUnmodifiableSet());
        return new BotSettings(groupId, token.trim(), adminIds);
    }

    private static String value(Properties properties, String property, String environment) {
        // 1. Системные переменные Windows
        String env = System.getenv(environment);

        if (env != null && !env.isBlank()) {
            return env.trim();
        }

        // 2. Переменные из файла .env
        String dotenv = properties.getProperty(environment);

        if (dotenv != null && !dotenv.isBlank()) {
            return dotenv.trim();
        }

        // 3. Старый формат application.properties
        String legacy = properties.getProperty(property);

        if (legacy != null && !legacy.isBlank()) {
            return legacy.trim();
        }

        return null;
    }
}
