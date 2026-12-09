package com.taskmanager.config;

import com.taskmanager.dialog.DialogManager;
import com.taskmanager.model.Role;
import com.taskmanager.model.Task;
import com.taskmanager.model.User;
import com.taskmanager.model.Workspace;
import com.taskmanager.persistence.PostgresDatabase;
import com.taskmanager.service.TaskService;
import com.taskmanager.service.UserService;
import com.taskmanager.storage.InMemoryTaskStorage;
import com.taskmanager.storage.InMemoryUserStorage;
import com.taskmanager.storage.TaskStorage;
import com.taskmanager.storage.UserStorage;
import com.taskmanager.storage.postgres.PostgresTaskStorage;
import com.taskmanager.storage.postgres.PostgresUserStorage;
import com.taskmanager.workspace.WorkspaceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

/** Builds services for either PostgreSQL or the local JSON fallback. */
public final class AppConfig implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(AppConfig.class);

    private final TaskStorage taskStorage;
    private final UserStorage userStorage;
    private final WorkspaceService workspaceService;
    private final TaskService taskService;
    private final UserService userService;
    private final Path dataDir;
    private final PostgresDatabase database;
    private final boolean jsonMode;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private AppConfig(Path dataDir, TaskStorage taskStorage, UserStorage userStorage,
                      WorkspaceService workspaceService, PostgresDatabase database, boolean jsonMode) {
        this.dataDir = dataDir;
        this.taskStorage = taskStorage;
        this.userStorage = userStorage;
        this.workspaceService = workspaceService;
        this.database = database;
        this.jsonMode = jsonMode;
        this.userService = new UserService(userStorage);
        this.taskService = new TaskService(taskStorage, userStorage);
    }

    public static AppConfig create(Properties properties) {
        Objects.requireNonNull(properties, "properties");
        String configuredDir = ConfigValues.get(properties, "data", "DATA_DIR", "data.dir");
        Path dir = Path.of(configuredDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось создать каталог данных: " + dir, e);
        }

        // EnvironmentConfig stores .env entries in Properties, so resolve both process
        // environment variables and uppercase keys loaded from the project-root .env.
        String dbUrl = ConfigValues.get(properties, "", "DB_URL", "db.url");
        if (dbUrl.isBlank()) {
            log.warn("PostgreSQL не настроен — используется JSON-хранилище в {}", dir);
            InMemoryTaskStorage tasks = new InMemoryTaskStorage(dir.resolve("tasks.json"));
            InMemoryUserStorage users = new InMemoryUserStorage(dir.resolve("users.json"));
            WorkspaceService workspaces = new WorkspaceService(dir.resolve("workspaces.json"));
            users.loadFromFile(dir.resolve("users.json").toString());
            tasks.loadFromFile(dir.resolve("tasks.json").toString());
            AppConfig config = new AppConfig(dir, tasks, users, workspaces, null, true);
            config.migrateLegacyTasks();
            return config;
        }

        String dbUser = ConfigValues.get(properties, "", "DB_USER", "POSTGRES_USER", "db.user");
        String dbPassword = ConfigValues.get(properties, "", "DB_PASSWORD", "POSTGRES_PASSWORD", "db.password");
        PostgresDatabase database = new PostgresDatabase(dbUrl, dbUser, dbPassword);
        try {
            PostgresTaskStorage tasks = new PostgresTaskStorage(database);
            PostgresUserStorage users = new PostgresUserStorage(database);
            WorkspaceService workspaces = new WorkspaceService(database);
            AppConfig config = new AppConfig(dir, tasks, users, workspaces, database, false);
            // Fresh PostgreSQL installation: legacy JSON import is deliberately disabled.
            // Old JSON files are ignored; new users, workspaces and tasks are created in PostgreSQL.
            log.info("Импорт старых JSON-данных отключён; PostgreSQL используется как новое хранилище");
            config.migrateLegacyTasks();
            log.info("Хранилище приложения: PostgreSQL");
            return config;
        } catch (RuntimeException e) {
            database.close();
            throw e;
        }
    }

    private void migrateLegacyTasks() {
        // Old tasks without workspaceId are moved to their creator's personal space.
        for (Task task : taskStorage.findAll()) {
            if (task.workspaceId() != null) continue;
            if (userService.findById(task.creatorId()) == null) {
                userStorage.save(new User(task.creatorId(), "user_" + task.creatorId(), Role.EXECUTOR));
            }
            Workspace personal = workspaceService.getOrCreate(task.creatorId(), task.creatorId(), false);
            taskStorage.save(task.withWorkspaceId(personal.id()));
            if (task.assigneeId() != null && userService.findById(task.assigneeId()) != null) {
                workspaceService.ensureMember(personal, task.assigneeId());
            }
        }
    }

    public TaskService taskService() { return taskService; }
    public UserService userService() { return userService; }
    public WorkspaceService workspaceService() { return workspaceService; }
    public DialogManager dialogManager() { return new DialogManager(taskService, userService); }
    public boolean usesDatabase() { return database != null; }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        if (database != null) {
            database.close();
            log.info("PostgreSQL storage closed");
            return;
        }
        if (jsonMode) {
            taskStorage.saveToFile(dataDir.resolve("tasks.json").toString());
            userStorage.saveToFile(dataDir.resolve("users.json").toString());
        }
    }
}
