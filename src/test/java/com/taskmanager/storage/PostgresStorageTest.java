package com.taskmanager.storage;

import com.taskmanager.model.Role;
import com.taskmanager.model.Task;
import com.taskmanager.model.TaskStatus;
import com.taskmanager.model.User;
import org.junit.jupiter.api.*;

import java.io.InputStream;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PostgresStorage — интеграция с PostgreSQL")
class PostgresStorageTest {

    private static DatabaseManager dbManager;
    private static boolean dbAvailable = false;

    private PostgresUserStorage userStorage;
    private PostgresTaskStorage taskStorage;

    @BeforeAll
    static void initDb() {
        try (InputStream is = PostgresStorageTest.class.getClassLoader()
                .getResourceAsStream("application.properties")) {
            Properties props = new Properties();
            if (is != null) props.load(is);

            String url = System.getenv().getOrDefault("DB_URL", props.getProperty("db.url"));
            String user = System.getenv().getOrDefault("DB_USER", props.getProperty("db.user"));
            String pass = System.getenv().getOrDefault("DB_PASSWORD", props.getProperty("db.password"));

            if (url != null && user != null && pass != null) {
                dbManager = new DatabaseManager(url, user, pass);
                try (Connection c = dbManager.getDataSource().getConnection()) {
                    dbAvailable = c.isValid(2);
                }
            }
        } catch (Exception ignored) {
            dbAvailable = false;
        }
    }

    @BeforeEach
    void setUp() {
        Assumptions.assumeTrue(dbAvailable, "PostgreSQL недоступен — тест пропущен");
        userStorage = new PostgresUserStorage(dbManager.getDataSource());
        taskStorage = new PostgresTaskStorage(dbManager.getDataSource());
    }

    @Test
    @DisplayName("полный CRUD цикл для User и Task в PostgreSQL")
    void fullCrudCycle() {
        String uniqueName = "test_user_" + System.nanoTime();
        User createdUser = userStorage.save(User.create(uniqueName, Role.MANAGER));
        assertNotNull(createdUser.id());

        User updatedUser = userStorage.save(createdUser.withRole(Role.EXECUTOR));
        assertEquals(Role.EXECUTOR, userStorage.findById(updatedUser.id()).orElseThrow().role());
        assertTrue(userStorage.findByUsername(uniqueName).isPresent());
        assertFalse(userStorage.findAll().isEmpty());

        Task task = Task.create("DB Test Task", createdUser.id())
                .withDescription("Описание")
                .withAssigneeId(createdUser.id())
                .withDeadline(LocalDateTime.now().minusHours(1));

        Task savedTask = taskStorage.save(task);
        assertNotNull(savedTask.id());

        Task updatedTask = taskStorage.save(savedTask.withStatus(TaskStatus.TO_DO));
        assertEquals(TaskStatus.TO_DO, taskStorage.findById(updatedTask.id()).orElseThrow().status());
        assertFalse(taskStorage.findByAssigneeId(createdUser.id()).isEmpty());
        assertFalse(taskStorage.findByCreatorId(createdUser.id()).isEmpty());
        assertFalse(taskStorage.findByStatus(TaskStatus.TO_DO).isEmpty());
        assertFalse(taskStorage.findOverdue(LocalDateTime.now()).isEmpty());

        // Очищаем тестовые данные за собой
        assertTrue(taskStorage.delete(savedTask.id()));
        assertTrue(userStorage.delete(createdUser.id()));
    }
}
