package com.taskmanager;

import com.taskmanager.config.AppConfig;
import com.taskmanager.config.BotSettings;
import com.taskmanager.util.Messages;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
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
        String localeCode = props.getProperty("bot.locale", "ru");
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

        // --- 3. Хранилища, сервисы и бот (работа с БД — внутри AppConfig) ---
        try (AppConfig app = AppConfig.create(props)) {
            TaskManagerBot bot = new TaskManagerBot(
                    settings.groupId(),
                    settings.accessToken(),
                    app.taskService(),
                    app.userService(),
                    settings.adminIds());

            GroupLongPollHandler handler = new GroupLongPollHandler(bot);

            logger.info("VK-бот запускается...");
            handler.run();
        } catch (Exception e) {
            logger.error("Ошибка при запуске бота", e);
        }
    }

    private static Properties loadProperties() {
        Properties props = new Properties();
        try (InputStream input = Main.class.getClassLoader()
                .getResourceAsStream("application.properties")) {
            if (input == null) {
                logger.error("Файл application.properties не найден в resources");
                return null;
            }
            props.load(input);
            return props;
        } catch (Exception e) {
            logger.error("Ошибка при чтении application.properties", e);
            return null;
        }
    }
}
