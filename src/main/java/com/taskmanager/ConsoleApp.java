package com.taskmanager;

import com.taskmanager.config.AppConfig;
import com.taskmanager.config.ConfigValues;
import com.taskmanager.config.EnvironmentConfig;
import com.taskmanager.dialog.DialogManager;
import com.taskmanager.dialog.command.CommandParser;
import com.taskmanager.dialog.command.CommandType;
import com.taskmanager.model.Role;
import com.taskmanager.model.User;
import com.taskmanager.util.Messages;

import java.util.Properties;
import java.util.Scanner;

public class ConsoleApp {

    public static void main(String[] args) {
        // Читаем настройки и ставим язык
        Properties props = EnvironmentConfig.load();
        String localeCode = ConfigValues.get(props, "ru", "BOT_LOCALE", "bot.locale");
        Messages.setLocale(localeCode);

        // Хранилище и сервисы собирает AppConfig (JSON-файлы в data/)
        try (AppConfig app = AppConfig.create(props)) {
            DialogManager dialogManager = app.dialogManager();

            // Демо-пользователи (создаются только при пустом хранилище)
            if (app.userService().findAll().isEmpty()) {
                app.userService().createUser("Aleksa", Role.MANAGER);
                app.userService().createUser("Petrov", Role.EXECUTOR);
                app.userService().createUser("Sidorov", Role.EXECUTOR);
            }

            User currentUser = app.userService().findByUsername("Aleksa");
            if (currentUser == null) {
                System.err.println("Не удалось найти пользователя Aleksa");
                return;
            }

            // Используем ключи из properties
            System.out.println(Messages.get("app.console_title"));
            System.out.println(Messages.get("app.logged_in", currentUser.username(), currentUser.role().getDisplayName()));
            System.out.println(Messages.get("app.enter_help") + "\n");

            Scanner scanner = new Scanner(System.in);
            while (true) {
                System.out.print(Messages.get("app.prompt"));
                String input = scanner.nextLine().strip();

                if (input.equalsIgnoreCase("exit") || input.equalsIgnoreCase("quit")) {
                    System.out.println(Messages.get("app.exit"));
                    break;
                }

                CommandType cmd = CommandParser.fromText(input);
                String response = dialogManager.processCommand(currentUser.id(), cmd, input);
                System.out.println(response);
            }
        }
    }
}
