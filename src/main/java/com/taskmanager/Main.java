package com.taskmanager;

import com.taskmanager.config.AppConfig;
import com.taskmanager.config.BotSettings;
import com.taskmanager.config.ConfigValues;
import com.taskmanager.config.EnvironmentConfig;
import com.taskmanager.util.Messages;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Properties;

public class Main {

    private static final Logger logger = LoggerFactory.getLogger(Main.class);

    public static void main(String[] args) {

        // --- 1. Читаем настройки ---
        Properties props = loadProperties();
        if (props == null) {
            return;
        }

        // Устанавливаем язык
        String localeCode = ConfigValues.get(props, "ru", "BOT_LOCALE", "bot.locale");
        Messages.setLocale(localeCode);
        logger.info("Установлен язык бота: {}", localeCode);

        // --- 2. Настройки VK (properties или переменные окружения) ---
        BotSettings settings;
        try {
            settings = BotSettings.from(props);
        } catch (IllegalArgumentException e) {
            logger.error("Некорректная конфигурация бота: {}", e.getMessage());
            return;
        }
        logger.info("Сообщество: {}, администраторов: {}",
                settings.groupId(), settings.adminIds().size());

        // --- 3. Хранилище (PostgreSQL или JSON), сервисы и бот ---
        try (AppConfig app = AppConfig.create(props)) {
            // Docker отправляет SIGTERM при штатной остановке контейнера.
            // Shutdown hook гарантирует сохранение JSON-файлов перед выходом JVM.
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    logger.info("Остановка: сохраняем данные...");
                    app.close();
                    logger.info("Данные сохранены.");
                } catch (Exception e) {
                    logger.error("Не удалось сохранить данные при остановке", e);
                }
            }, "app-shutdown"));

            logger.info("Хранилище данных: {}", app.usesDatabase() ? "PostgreSQL" : "JSON-файлы");

            TaskManagerBot bot = new TaskManagerBot(
                    settings.groupId(),
                    settings.accessToken(),
                    app.taskService(),
                    app.userService(),
                    app.workspaceService(),
                    settings.adminIds());

            GroupLongPollHandler handler = new GroupLongPollHandler(bot);

            logger.info("VK-бот запускается...");
            handler.run();
        } catch (Exception e) {
            logger.error("Ошибка при запуске бота", e);
        }
    }

    private static Properties loadProperties() {
        try {
            return EnvironmentConfig.load();
        } catch (Exception e) {
            logger.error("Ошибка при чтении конфигурации .env", e);
            return null;
        }
    }
}
