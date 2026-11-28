# task-manager-bot

Менеджер задач и VK-бот: создание задач, назначение исполнителей, смена статусов,
дедлайны, подзадачи и зависимости между задачами.

## Возможности

- **Несколько VK-аккаунтов одновременно**: каждый пользователь получает свой профиль
  (id = VK ID), роль и список задач; бот работает и в личных сообщениях, и в беседах.
- Роли: менеджер (назначает, ставит дедлайны), исполнитель (создаёт задачи и меняет статусы),
  наблюдатель. Администраторы задаются списком VK ID в настройках.
- Полноценный слой БД на Hibernate/JPA, SQL вынесен из кода.
- Деплой одной командой: PostgreSQL + бот в Docker Compose.

## Стек

- Java 17, Maven
- **Hibernate ORM 6 (JPA)** + HikariCP — работа с базой данных
- PostgreSQL — рабочая БД, H2 (in-memory) — БД для тестов
- JUnit 5 + **Mockito** — тесты
- Jackson — файловое хранилище в памяти, Gson/logback — VK-бот
- Docker / Docker Compose — деплой

## Архитектура

```
com.taskmanager
├── model/          доменные модели (records): User, Task, Role, TaskStatus
├── service/        бизнес-логика: TaskService, UserService
├── storage/        интерфейсы хранилищ + реализация в памяти
├── persistence/    ВСЯ работа с БД (Hibernate)
│   ├── Database.java            — SessionFactory, транзакции, инициализация схемы
│   ├── DatabaseSettings.java    — настройки подключения (db.*)
│   ├── SchemaInitializer.java   — применяет db/schema.sql
│   ├── entity/                  — JPA-сущности UserEntity, TaskEntity
│   ├── mapper/                  — преобразование entity ⇄ домен
│   └── repository/              — UserRepository, TaskRepository (HQL)
├── dialog/         разбор команд и сценарии диалога
├── vk/             клавиатуры и DTO VK
└── config/         AppConfig (ручной DI), BotSettings (VK + администраторы)
```

Сервисы зависят только от интерфейсов `TaskStorage` / `UserStorage` и не знают,
где лежат данные. Конкретную реализацию выбирает `AppConfig`.

## Работа с базой данных

Вся работа с БД вынесена в пакет `com.taskmanager.persistence`:

- **SQL отсутствует в Java-коде.** DDL лежит в [`src/main/resources/db/schema.sql`](src/main/resources/db/schema.sql),
  выборки описаны на HQL в репозиториях. Java только читает скрипт схемы и исполняет его.
- JPA-сущности (`UserEntity`, `TaskEntity`) не протекают в бизнес-логику:
  их преобразуют мапперы (`UserEntityMapper`, `TaskEntityMapper`).
- Списки связей задачи (`subtaskIds`, `blockedByIds`, `blocksIds`) хранятся
  в отдельных таблицах через `@ElementCollection`.
- Транзакциями управляет `Database#inTransaction`, сессия открывается/закрывается там же.
- Если у пользователя заранее известен id (VK ID), он сохраняется как есть;
  иначе id выдаёт последовательность `users_id_seq`.

### Подключение PostgreSQL

Параметры берутся из `application.properties` (`db.*`) или переменных окружения
`DB_URL`, `DB_USER`, `DB_PASSWORD`, `DB_POOL_SIZE`, `DB_SHOW_SQL` (окружение приоритетнее):

```properties
db.url=jdbc:postgresql://localhost:5432/taskmanager
db.user=taskmanager
db.password=taskmanager
db.pool.size=10
db.show.sql=false
```

Если `db.url` не задан, приложение запускается с хранилищем в памяти
(данные не сохраняются) — удобно для демонстрации без БД.

Схема создаётся автоматически при старте (`CREATE TABLE IF NOT EXISTS`).

## Мультиаккаунтность

- Автор сообщения определяется по `from_id`, ответ отправляется в `peer_id`:
  в личке это один и тот же пользователь, в беседе — каждый участник получает
  свой профиль, а ответ уходит в чат.
- При первом сообщении аккаунт регистрируется в БД: `users.id` = VK ID,
  `users.username` = `user_<VK ID>`. Повторные сообщения используют того же пользователя.
- Роли: VK ID из `BOT_ADMINS` (или `bot.admins`) получают роль **менеджера**;
  если список пуст, менеджером становится первый зарегистрировавшийся, остальные — исполнители.
  Администратор из списка автоматически повышается до менеджера при следующем сообщении.
- Сообщения от других сообществ и ботов (`from_id < 0`) игнорируются.
- Команда `whoami` — показать свой VK ID, имя и роль.
- Назначение задачи: `assign 5 @user_292228547` или по числовому ID — `assign 5 292228547`.

## Тесты

```bash
mvn test
```

- `*RepositoryTest` — интеграционные тесты слоя БД на H2 (та же схема `db/schema.sql`);
- `PostgresIntegrationTest` — необязательный smoke-тест против реального PostgreSQL
  (пропускается, если не задан `SMOKE_DB_URL`; см. javadoc класса);
- `*ServiceMockitoTest` — unit-тесты сервисов с моками хранилищ (Mockito, без БД);
- `TaskManagerBotTest` — мультиаккаунтность: разные `from_id`, беседы, роли администраторов;
- остальные тесты — модели, диалоги, in-memory хранилища, VK.

## Деплой (Docker Compose)

В репозитории: [`Dockerfile`](Dockerfile), [`docker-compose.yml`](docker-compose.yml),
шаблон настроек [`.env.example`](.env.example).

1. Настройте окружение:

   ```bash
   copy .env.example .env      # Windows
   cp .env.example .env        # Linux/macOS
   ```

   В `.env` укажите пароль БД, `VK_GROUP_ID`, токен сообщества `VK_ACCESS_TOKEN`
   и при необходимости список администраторов `BOT_ADMINS` (VK ID через запятую).

2. Поднимите контейнеры:

   ```bash
   docker compose up -d --build
   ```

3. Проверьте состояние:

   ```bash
   docker compose ps           # оба сервиса healthy/running
   docker compose logs -f bot  # "Подключение к БД установлено", "Long Poll инициализирован"
   ```

4. Остановка / удаление (том с данными сохраняется):

   ```bash
   docker compose down          # остановить
   docker compose down -v       # остановить и удалить данные БД
   ```

Что происходит при запуске:

- контейнер `taskmanager-db` (PostgreSQL 16) создаёт БД и проходит healthcheck;
- бот стартует только после готовности БД, применяет `db/schema.sql` и подключается к VK;
- при сетевых ошибках или проблемах с токеном Long Poll переподключается, контейнер не падает;
- политика `restart: unless-stopped` поднимает сервисы после перезагрузки Docker.

Подключиться к БД из контейнера:

```bash
docker compose exec db psql -U taskmanager -d taskmanager -c "\dt"
docker compose exec db psql -U taskmanager -d taskmanager -c "select id, username, role from users;"
```

### Требования к сообществу VK

- В сообществе включены сообщения, Long Poll доступен токену с правами на сообщения.
- Бот добавлен в беседу (для работы в чатах) либо используется в личных сообщениях.
- При первом сообщении пользователь получает приветствие; `whoami` покажет его профиль.

## Локальный запуск без Docker

```bash
# VK-бот (нужны db.url и vk.access.token в application.properties или переменные окружения)
mvn compile exec:java -Dexec.mainClass=com.taskmanager.Main

# консольный режим (без VK)
mvn compile exec:java -Dexec.mainClass=com.taskmanager.ConsoleApp
```

или `run.bat` (Windows).
