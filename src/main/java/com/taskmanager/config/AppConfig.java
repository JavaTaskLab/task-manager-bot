package com.taskmanager.config;

import com.taskmanager.dialog.DialogManager;
import com.taskmanager.persistence.Database;
import com.taskmanager.persistence.DatabaseSettings;
import com.taskmanager.persistence.repository.TaskRepository;
import com.taskmanager.persistence.repository.UserRepository;
import com.taskmanager.service.TaskService;
import com.taskmanager.service.UserService;
import com.taskmanager.storage.InMemoryTaskStorage;
import com.taskmanager.storage.InMemoryUserStorage;
import com.taskmanager.storage.TaskStorage;
import com.taskmanager.storage.UserStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.Properties;

/**
 * Единая точка сборки зависимостей (ручной DI).
 *
 * <p>Выбирает хранилище:
 * <ul>
 *   <li>{@code db.url} задан — PostgreSQL + Hibernate ({@link TaskRepository}, {@link UserRepository});</li>
 *   <li>{@code db.url} не задан — хранилище в памяти (для запуска без БД и тестов).</li>
 * </ul>
 */
public final class AppConfig implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(AppConfig.class);

    private final Database database;
    private final TaskService taskService;
    private final UserService userService;

    private AppConfig(Database database, TaskStorage taskStorage, UserStorage userStorage) {
        this.database = database;
        this.taskService = new TaskService(taskStorage, userStorage);
        this.userService = new UserService(userStorage);
    }

    public static AppConfig create(Properties properties) {
        Objects.requireNonNull(properties, "properties");

        if (DatabaseSettings.isConfigured(properties)) {
            Database database = Database.connect(DatabaseSettings.from(properties));
            log.info("Хранилище: PostgreSQL (Hibernate)");
            return new AppConfig(database, new TaskRepository(database), new UserRepository(database));
        }

        log.warn("db.url не задан — данные хранятся в памяти и не сохраняются между запусками");
        return new AppConfig(null, new InMemoryTaskStorage(), new InMemoryUserStorage());
    }

    public TaskService taskService() {
        return taskService;
    }

    public UserService userService() {
        return userService;
    }

    public DialogManager dialogManager() {
        return new DialogManager(taskService, userService);
    }

    public boolean usesDatabase() {
        return database != null;
    }

    @Override
    public void close() {
        if (database != null) {
            database.close();
        }
    }
}
