package com.taskmanager.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Loads the single project-root .env file for local runs. Docker supplies the same values as env vars. */
public final class EnvironmentConfig {
    private static final Logger log = LoggerFactory.getLogger(EnvironmentConfig.class);
    private static final Path DOTENV_PATH = Path.of(".env");

    private EnvironmentConfig() { }

    public static Properties load() {
        Properties properties = new Properties();
        if (Files.isRegularFile(DOTENV_PATH)) {
            try (BufferedReader reader = Files.newBufferedReader(DOTENV_PATH, StandardCharsets.UTF_8)) {
                parseDotEnv(reader, properties);
                log.info("Конфигурация загружена из {}", DOTENV_PATH.toAbsolutePath().normalize());
            } catch (IOException | IllegalArgumentException e) {
                throw new IllegalStateException("Не удалось прочитать .env в корне проекта: " + e.getMessage(), e);
            }
        } else {
            log.debug("Файл .env не найден в текущем каталоге; будут использованы переменные окружения");
        }
        return properties;
    }

    static void parseDotEnv(BufferedReader reader, Properties target) throws IOException {
        String line;
        int lineNumber = 0;
        while ((line = reader.readLine()) != null) {
            lineNumber++;
            if (lineNumber == 1 && line.startsWith("\uFEFF")) {
                line = line.substring(1); // tolerate UTF-8 BOM created by some Windows editors
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            if (trimmed.startsWith("export ")) trimmed = trimmed.substring("export ".length()).trim();

            int separator = trimmed.indexOf('=');
            if (separator <= 0) {
                throw new IllegalArgumentException("Некорректная строка .env №" + lineNumber + ": ожидается KEY=VALUE");
            }

            String key = trimmed.substring(0, separator).trim();
            if (!key.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                throw new IllegalArgumentException("Некорректное имя переменной .env в строке " + lineNumber);
            }

            String value = trimmed.substring(separator + 1).trim();
            if (value.length() >= 2) {
                char first = value.charAt(0);
                char last = value.charAt(value.length() - 1);
                if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                    value = value.substring(1, value.length() - 1);
                }
            }
            target.setProperty(key, value);
        }
    }
}
