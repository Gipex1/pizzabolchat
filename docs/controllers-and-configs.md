# Разбор контроллеров и конфигов Pizzabolchat

Документ описывает, за что отвечает каждый контроллер и каждый конфигурационный класс,
что делает каждый метод и как это связано с остальным приложением.

---

## 1. Общая картина

Приложение — Spring Boot REST API + WebSocket (STOMP/SockJS) для анонимного чата.

```
src/main/java/com/example/pizzabolchat/
├── controller/      REST-контроллеры (пользователи, слопы, админка)
├── anonchat/        WebSocket-контроллер и handshake-интерсептор анонимного чата
├── config/          Spring-конфигурация, Security, WebSocket, бутстрап БД
├── service/         бизнес-логика
├── repository/      Spring Data JPA репозитории
├── model/           JPA-сущности
├── dto/             DTO запросов и ответов
├── exception/       AuthException и глобальный обработчик ошибок
└── security/        UserPrincipal для WebSocket-сессии
```

Важно: Spring Security в проекте **не закрывает** эндпоинты (`anyRequest().permitAll()`).
Реальная авторизация сделана вручную: контроллеры достают `Authorization: Bearer <token>`,
а сервисы проверяют токен через таблицу `auth_sessions`. Для админки дополнительно
проверяется роль (`user`, `moderator`, `admin`).

---

## 2. Контроллеры

### 2.1. `UserController`

**Файл:** `controller/UserController.java`
**Базовый путь:** `/api/users`
**Назначение:** регистрация, вход, просмотр пользователей, управление своим профилем
(email, пароль, удаление аккаунта).

| Метод | URL | Тело запроса | Ответ | Что делает |
|---|---|---|---|---|
| POST | `/api/users/register` | `RegUser { email, password }` | `201`, `AuthResponse { userId, email, token }` | Регистрирует пользователя и сразу логинит его, возвращая токен. |
| POST | `/api/users/login` | `LoginRequest { email, password }` | `200`, `AuthResponse` | Проверяет email/пароль, создаёт сессию и возвращает токен. |
| GET | `/api/users` | — | `200`, `[{ id, email }]` | Возвращает список всех пользователей (id + email). |
| GET | `/api/users/{id}` | — | `200`, `{ id, email }` | Возвращает одного пользователя по id. |
| GET | `/api/users/profile` | — (нужен `Authorization: Bearer <token>`) | `200`, `{ id, email, created_at, rating, tokens }` | Профиль текущего пользователя по токену. |
| PATCH | `/api/users/{id}/email` | `UpdateEmailRequest { email }` | `200`, `{ message }` | Меняет email текущего пользователя по токену. `{id}` в пути фактически не используется. |
| PATCH | `/api/users/{id}/password` | `ChangePasswordRequest { oldPassword, newPassword }` | `200`, `{ message }` | Меняет пароль текущего пользователя по токену. `{id}` в пути не используется. |
| DELETE | `/api/users/{id}` | `DeleteAccountRequest { password }` | `200`, `{ message }` | Удаляет аккаунт текущего пользователя по токену после проверки пароля. `{id}` в пути не используется. |

**Разбор методов:**

- `register(RegUser)` — вызывает `UserService.register()` (создаёт `User` + `Profile`,
  хеширует пароль BCrypt), затем `UserService.login()` (создаёт `AuthSession`).
  Возвращает `201 Created` и токен.
- `login(LoginRequest)` — вызывает `UserService.login()`, затем `getUserByEmail()`,
  чтобы вернуть id и email вместе с токеном.
- `getAllUsers()` — `UserService.getAllUsers()`, вручную мапит в `{id, email}`,
  чтобы не отдавать `passwordHash`.
- `getUserById(id)` — `UserService.getUserById()`, отдаёт только `id` и `email`.
- `getMyProfile(authHeader)` — извлекает токен, находит пользователя, собирает ответ:
  `rating` и `tokens` берутся из `Profile`, если профиль есть; иначе `0.0` и `7`.
  Ловит `AuthException` → `401`, прочие `RuntimeException` → `400`.
- `updateEmail(id, authHeader, request)` — токен важнее `id`; вызывает
  `UserService.updateEmailByToken()`. `AuthException` → `401`,
  `IllegalStateException` (email занят) → `409`, остальное → `400`.
- `changePassword(id, authHeader, request)` — вызывает `changePasswordByToken()`;
  неверный старый пароль/короткий новый → `400`, новый совпадает со старым → `409`.
- `deleteAccount(id, authHeader, request)` — вызывает `deleteAccountByToken()`
  после проверки пароля; ошибки авторизации → `401`, остальное → `400`.

**Приватные помощники:**

- `tokenFrom(authHeader)` — проверяет наличие `Bearer ` и возвращает сам токен,
  иначе кидает `AuthException("Токен не передан")`.
- `error(status, message)` — собирает JSON `{ "error": message }` с нужным статусом.

> Замечание: в путях `PATCH`/`DELETE` есть `{id}`, но он не сверяется с владельцем токена.
> Фактически операция всегда применяется к пользователю из токена.

---

### 2.2. `SlopController`

**Файл:** `controller/SlopController.java`
**Базовый путь:** `/api/slops`
**Назначение:** основной функционал «слопов» — пользователь задаёт вопрос,
другой пользователь забирает его и отвечает в течение 60 секунд.
Все методы требуют `Authorization: Bearer <token>`, кроме получения картинки.

| Метод | URL | Тело / параметры | Ответ | Что делает |
|---|---|---|---|---|
| POST | `/api/slops` | `AskRequest { question }` | `200`, `SlopDto { id, question, deadlineAt }` | Создаёт вопрос (turn + сообщение), списывает 1 токен, рассылает вопрос в `/topic/slops`. |
| GET | `/api/slops` | — | `200`, `[SlopDto]` | Список ожидающих вопросов, которые ещё никто не забрал и у которых не истёк дедлайн. |
| GET | `/api/slops/my` | — | `200`, `[MySlopDto]` | Все слопы пользователя (и заданные им, и взятые на ответ). |
| GET | `/api/slops/all` | — | `200`, `[MySlopDto]` | Дубликат `/my`: вызывает тот же `slopService.my()`. |
| GET | `/api/slops/recent` | — | `200`, `[MySlopDto]` | «Недавние» слопы; заодно архивирует старые и обновляет `last_seen_at`. |
| GET | `/api/slops/history` | — | `200`, `[ChatHistory]` | История переписок пользователя по turn-ам, с сообщениями и ролями asker/responder. |
| DELETE | `/api/slops/history` | `?chatId=` (необязательно) | `200`, `{ message }` | Очищает историю: один чат (`chatId`) или всю (`chatId` не передан). |
| POST | `/api/slops/{id}/claim` | — | `200`, `SlopDto` | Пользователь забирает вопрос на себя; нельзя брать свой; ставится дедлайн 60 сек. |
| POST | `/api/slops/images` | `multipart/form-data`, поле `file` | `200`, `{ url }` | Загружает картинку (PNG/JPEG/WEBP/GIF, до 5 МБ) и возвращает URL. |
| GET | `/api/slops/images/{filename}` | — | `200`, файл или `404` | Отдаёт загруженную картинку с правильным `Content-Type`. |
| POST | `/api/slops/{id}/answer` | `AnswerRequest { text, imageUrl }` | `200`, `{ message }` | Отправляет ответ на забранный вопрос, начисляет +1 токен, шлёт событие автору. |
| POST | `/api/slops/{id}/timeout` | — | `200`, `{ message }` | Досрочно освобождает вопрос (эквивалент истечения времени) и штрафует ответчика. |
| POST | `/api/slops/messages/{messageId}/rate` | `RateRequest { like }` | `200`, `{ massage }` | Автор вопроса ставит лайк/дизлайк ответу (±10 к рейтингу ответчика). |

**Разбор методов:**

- `ask(authHeader, AskRequest)` — `current()` достаёт пользователя из токена,
  `SlopService.ask()` валидирует вопрос (не пустой, ≤ 444 символов), проверяет токены,
  создаёт `Chat`, `ChatTurn` со статусом `waiting`, первое `Message`, добавляет участника.
  Ошибки: нет токена → `401`, нет токенов → `409`, пустой/длинный вопрос → `400`.
- `waiting(authHeader)` — проверяет токен и возвращает `SlopService.waiting()`.
- `my(authHeader)` — `SlopService.my()`; отдаёт вопросы, где пользователь asker или responder.
- `all(authHeader)` — по факту то же самое, что `my()` (возможная опечатка/наследие).
- `recent(authHeader)` — `SlopService.recent()`: если пользователь не заходил 24 часа,
  старые turn-ы архивируются, затем обновляется `last_seen_at` и отдаётся список.
- `history(authHeader)` — `SlopService.history()`: группирует сообщения по turn,
  определяет роль отправителя (`asker`/`responder`), отдаёт картинки и время.
- `clearHistory(authHeader, chatId)` — ставит `cleared_at` в `chat_members`
  для одного чата или для всех чатов пользователя.
- `claim(id, authHeader)` — `SlopService.claim()`: проверяет, что turn свободен
  и это не свой вопрос, назначает responder и новый дедлайн.
- `uploadImage(authHeader, file)` — проверяет токен, затем `ImageStorageService.store()`
  (тип, размер, безопасное имя, запись в `uploads/slops`).
- `image(filename)` — `ImageStorageService.load()`; защита от path traversal,
  если файла нет → `404`.
- `answer(id, authHeader, AnswerRequest)` — `SlopService.answer()`: проверяет,
  что turn закреплён именно за этим пользователем и дедлайн не вышел, сохраняет
  сообщение (текст и/или картинку), ставит `answered`, начисляет токен,
  отправляет `AnswerEvent` автору в `/queue/answers`.
- `timeout(id, authHeader)` — `SlopService.fail()`: освобождает turn, если он всё ещё
  закреплён за пользователем; списывает 2 токена и 1 рейтинг.
- `rate(messageId, authHeader, RateRequest)` — `RatingService.rateMessage()`:
  оценивать может только автор вопроса, только после ответа и только один раз.

**Приватные помощники:**

- `current(authHeader)` — проверяет `Bearer ` и возвращает `User` по токену.
- `error(status, message)` — JSON `{ "error": message }`.

> Замечание: в ответе на `rate` ключ написан как `massage` (опечатка), а не `message`.
> `GET /all` — дубликат `GET /my`; если задумывался общий список, логика не реализована.

---

### 2.3. `AdminController`

**Файл:** `controller/AdminController.java`
**Базовый путь:** `/api/admin`
**Назначение:** вход в админку и модерация пользователей.
Все методы, кроме `/login`, требуют токен **staff-пользователя**
(`moderator` или `admin`); проверка — `UserService.requireStaff()`.

| Метод | URL | Тело | Ответ | Что делает |
|---|---|---|---|---|
| POST | `/api/admin/login` | `LoginRequest { email, password }` | `200`, `AdminLoginResponse { token, email, role }` | Вход для staff; сессия на 12 часов вместо 30 дней. |
| GET | `/api/admin/users` | — (Bearer token) | `200`, `[AdminUserDto]` | Список всех пользователей с ролью и статусом бана, сортировка по id. |
| GET | `/api/admin/users/{id}/history` | — (Bearer token) | `200`, `[AdminHistoryMessageDto]` | Вся переписка пользователя по чатам: кто отправитель, кто получатель, текст/картинка. |
| POST | `/api/admin/users/{id}/ban` | — (Bearer token) | `200`, `{ message }` | Банит пользователя и удаляет все его сессии. |
| POST | `/api/admin/users/{id}/unban` | — (Bearer token) | `200`, `{ message }` | Снимает бан. |

**Разбор методов:**

- `login(LoginRequest)` — `AdminService.login()` → `UserService.loginAdmin()`:
  проверяет пароль, роль (`isStaff()`), бан; создаёт сессию на 12 часов.
  Любая ошибка → `401`.
- `users(authHeader)` — `AdminService.getUsers()`: `requireStaff()`, затем
  `findAll` с сортировкой по id и маппинг в DTO (id, email, isBanned, role, createdAt).
- `history(id, authHeader)` — `AdminService.getHistory()`: `requireStaff()`,
  проверяет существование пользователя, собирает все сообщения из его чатов,
  подставляет email получателя(ей) и тип сообщения.
- `ban(id, authHeader)` — `AdminService.ban()`: нельзя банить себя; админа может
  банить только админ и нельзя банить последнего админа; после бана удаляются
  все `auth_sessions` пользователя.
- `unban(id, authHeader)` — `AdminService.unban()`: просто снимает флаг бана.

**Приватные помощники:** `tokenFrom()` и `error()` — такие же, как в других контроллерах.

---

### 2.4. `AnonymousChatController`

**Файл:** `anonchat/AnonymousChatController.java`
**Тип:** WebSocket/STOMP-контроллер (`@Controller`, не REST)
**Назначение:** простой анонимный чат, куда может писать любой без регистрации.

| STOMP-назначение | Ответ | Что делает |
|---|---|---|
| `SEND /app/anonchat/send` | broadcast в `/topic/anonchat/messages` | Принимает `{ content }`, проверяет длину (до 500 символов), подставляет имя гостя и рассылает сообщение всем. |

**Разбор методов:**

- `send(ChatMessageRequest, sessionAttributes)`:
  - `null`/пустой контент → `IllegalArgumentException`;
  - длина после `trim()` > 500 → `IllegalArgumentException`;
  - имя берётся из атрибута сессии `anonymousChatName` (его ставит
    `AnonymousChatHandshakeInterceptor`), если нет — `"Guest"`;
  - возвращает `ChatMessage { sender, content, sentAt }`, Spring отправляет его
    в `/topic/anonchat/messages` благодаря `@SendTo`.

**Вложенные record-ы:**

- `ChatMessageRequest(String content)` — входящее сообщение.
- `ChatMessage(String sender, String content, String sentAt)` — исходящее сообщение.

---

### 2.5. `GlobalExceptionHandler`

**Файл:** `exception/GlobalExceptionHandler.java`
**Назначение:** последний рубеж обработки ошибок.

- `handle(Exception)` — ловит любое необработанное исключение, пишет стек в лог
  и возвращает `500` с JSON `{ "error": "<Тип>: <сообщение>" }`.
  Контроллеры при этом часто ловят ожидаемые исключения сами и отдают более
  точные коды (`400`, `401`, `409`).

---

## 3. Конфигурация

### 3.1. `PizzabolchatApplication`

**Файл:** `PizzabolchatApplication.java`
**Назначение:** точка входа Spring Boot.

- `@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)` —
  отключает стандартного пользователя Spring Security (нам не нужен, авторизация своя).
- `@EnableScheduling` — включает `@Scheduled`-задачи (архивация turn-ов и
  освобождение просроченных ответов в `SlopService`).
- `main()` — запускает приложение.

---

### 3.2. `SecurityConfig`

**Файл:** `config/SecurityConfig.java`
**Назначение:** настройка HTTP-безопасности и CORS.

**Методы:**

- `filterChain(HttpSecurity)`:
  - включает CORS с настройками из `corsConfigurationSource()`;
  - отключает CSRF (REST API без cookie-сессий);
  - отключает `httpBasic` и `formLogin` (используются собственные Bearer-токены);
  - разрешает без авторизации `/api/users/register` и `/api/users/login`;
  - `anyRequest().permitAll()` — остальные запросы тоже пропускаются,
    потому что проверка токена/роли делается в контроллерах и сервисах.
- `corsConfigurationSource()` — разрешает источники:
  `pizzabolchat.ru`, `www.pizzabolchat.ru`, `109.120.133.51`,
  `localhost:*`, `127.0.0.1:*`; методы `GET/POST/PUT/PATCH/DELETE/OPTIONS`,
  любые заголовки, `allowCredentials = true`; применяется ко всем путям `/**`.

> Практический вывод: Spring Security здесь «пропускающий». Если добавлять новый
> защищённый эндпоинт, проверку токена нужно делать вручную, как в существующих
> контроллерах, либо переписать правила доступа здесь.

---

### 3.3. `PasswordConfig`

**Файл:** `config/PasswordConfig.java`
**Назначение:** бин кодировщика паролей.

- `passwordEncoder()` — возвращает `BCryptPasswordEncoder`.
  Используется в `UserService` и `AdminInitializer` для хеширования и проверки паролей.

---

### 3.4. `WebSocketConfig`

**Файл:** `config/WebSocketConfig.java`
**Назначение:** настройка STOMP/SockJS: эндпоинты, брокер, интерсепторы.

**Методы:**

- `registerStompEndpoints(registry)`:
  - ставит кастомный `StompSubProtocolErrorHandler`, который логирует ошибку
    обработки STOMP-сообщения (команду и destination) без содержимого сообщений;
  - регистрирует `/ws` (основной чат соискателей/ответчиков) с SockJS;
  - регистрирует `/anonchat/ws` (анонимный чат) с SockJS и
    `AnonymousChatHandshakeInterceptor`;
  - для обоих задаёт разрешённые origin-ы (прод-домены, IP, localhost).
- `configureMessageBroker(registry)`:
  - `enableSimpleBroker("/topic", "/queue")` — встроенный брокер для рассылок;
  - `setApplicationDestinationPrefixes("/app")` — префикс `@MessageMapping`;
  - `setUserDestinationPrefix("/user")` — префикс персональных очередей
    (`/queue/answers`, `/queue/tokens`, `/queue/rating`, `/queue/penalty`).
- `configureClientInboundChannel(registration)` — подключает
  `AuthChannelInterceptor` ко входящему каналу (проверка токена при CONNECT).
- `stackTraceWithoutMessages(Throwable)` — собирает стек-трейс по цепочке cause
  без текстов сообщений (чтобы не светить данные в логах).

---

### 3.5. `AuthChannelInterceptor`

**Файл:** `config/AuthChannelInterceptor.java`
**Назначение:** авторизация WebSocket-подключений на этапе STOMP `CONNECT`.

**Метод `preSend(message, channel)`:**

1. Достаёт `StompHeaderAccessor`.
2. Если это команда `CONNECT`:
   - если в атрибутах сессии стоит `anonymousChat = true` — пропускает без токена
     (это анонимный чат);
   - иначе ищет токен в native-header `token`, затем в `Authorization: Bearer ...`;
   - если токена нет → `MessageDeliveryException("Токен не передан")`;
   - проверяет токен через `UserService.getUserByToken()`;
   - при успехе ставит `accessor.setUser(new UserPrincipal(user.getId()))`,
     чтобы `convertAndSendToUser(id, ...)` знал, кому отправлять;
   - при `AuthException` → `MessageDeliveryException` с тем же текстом.
3. Возвращает сообщение дальше.

---

### 3.6. `AnonymousChatHandshakeInterceptor`

**Файл:** `anonchat/AnonymousChatHandshakeInterceptor.java`
**Назначение:** подготовка сессии для анонимного чата до установки WebSocket-соединения.

**Константы:**

- `SESSION_ATTRIBUTE = "anonymousChat"` — флаг, что это анонимная сессия.
- `NAME_ATTRIBUTE = "anonymousChatName"` — имя гостя.

**Методы:**

- `beforeHandshake(...)` — кладёт в атрибуты `anonymousChat = true` и
  случайное имя `Guest-XXXX` (4 символа UUID); всегда возвращает `true`.
- `afterHandshake(...)` — пустой, ничего не делает.

---

### 3.7. `AdminInitializer`

**Файл:** `config/AdminInitializer.java`
**Назначение:** создать/назначить первого администратора при старте приложения.
Реализует `ApplicationRunner`, поэтому выполняется после поднятия контекста.

**Поля из окружения:**

- `INIT_ADMIN_EMAIL` — email администратора.
- `INIT_ADMIN_PASSWORD` — пароль (используется только при создании нового пользователя).

**Методы:**

- `run(args)` — вызывает `bootstrap()`, любые ошибки логирует, но не роняет приложение.
- `bootstrap()`:
  - если email или пароль пустые — ничего не делает;
  - если в БД уже есть хотя бы один `admin` — ничего не делает;
  - если пользователь с таким email есть — повышает его до `admin` и создаёт профиль;
  - если нет — создаёт пользователя с BCrypt-паролем, ролью `admin` и профилем.
- `ensureProfile(user, email)` — если профиля нет, создаёт его:
  username = часть email до `@`, аватар `#`, рейтинг `0`.
- `isBlank(value)` — утилита проверки пустой строки.

> Важно: если в базе уже есть админ, `INIT_ADMIN_*` игнорируются. Пароль существующего
> пользователя не меняется — только роль.

---

### 3.8. `DatabaseBootstrap`

**Файл:** `config/DatabaseBootstrap.java`
**Назначение:** «догоняющие» миграции на уровне JDBC, чтобы приложение могло
работать со старой/восстановленной БД без ручных правок.

Слушает `ApplicationReadyEvent` (после полного старта).

**Методы:**

- `ensureAdminProtection()`:
  - создаёт/пересоздаёт функцию `prevent_last_admin_removal()`, которая запрещает
    удалить последнего админа или понизить его роль;
  - пересоздаёт триггер `trg_protect_last_admin` на `users` (BEFORE UPDATE OR DELETE);
  - ошибки логирует как warning.
- `ensureHistorySupport()`:
  - добавляет `chat_members.cleared_at`, если её нет;
  - добавляет `chat_turns.created_at`, если её нет;
  - заполняет `created_at` старых turn-ов по `answered_at`/`deadline_at`/`now()`;
  - удаляет дубликаты `chat_members` по `(chat_id, user_id)`;
  - заменяет старый индекс `idx_chat_mem_us` на уникальный
    `idx_chat_members_chat_user(chat_id, user_id)`;
  - ошибки логирует как warning.

> Это не замена нормальным миграциям (Flyway/Liquibase), а страховка для текущего
> стенда. При чистой БД эти команды просто ничего не ломают.

---

### 3.9. `application.properties`

**Файл:** `src/main/resources/application.properties`

| Свойство | Значение | Смысл |
|---|---|---|
| `spring.application.name` | `pizzabolchat` | Имя приложения. |
| `spring.datasource.url` | `jdbc:postgresql://localhost:5432/pizzabolchat_db` | Подключение к Postgres (локально/через SSH-туннель). |
| `spring.datasource.username` | `admin` | Пользователь БД. |
| `spring.datasource.password` | `admin` | Пароль БД. |
| `spring.jpa.hibernate.ddl-auto` | `update` | Hibernate сам добавляет недостающие колонки/таблицы. |
| `spring.jpa.show-sql` | `true` | Печатать SQL в лог (удобно при отладке, шумно в проде). |
| `app.upload-dir` | `uploads` | Базовая папка для картинок; `ImageStorageService` пишет в `uploads/slops`. |
| `spring.servlet.multipart.max-file-size` | `5MB` | Максимальный размер одного файла. |
| `spring.servlet.multipart.max-request-size` | `6MB` | Максимальный размер всего multipart-запроса. |

В Docker эти значения переопределяются переменными окружения из `docker-compose.yml`
(`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`,
`SPRING_JPA_HIBERNATE_DDL_AUTO`, `SPRING_JPA_SHOW_SQL`), а URL указывает на хост `db`.

---

## 4. Кратко про сервисы, на которые опираются контроллеры

Чтобы было понятно, что именно вызывает каждый эндпоинт:

- **`UserService`** — регистрация, логин (30 дней) и логин staff (12 часов),
  SHA-256 хеш токена в `auth_sessions`, проверка токена, смена email/пароля,
  удаление аккаунта, `requireStaff()` для админки.
- **`SlopService`** — жизненный цикл вопроса: `ask` → `claim` → `answer`
  (или `fail`/таймаут), токены (старт 7, вопрос −1, ответ +1, провал −2),
  рейтинг (−1 за провал), WebSocket-события, архивация старых turn-ов,
  очистка истории.
- **`AdminService`** — вход staff, список пользователей, бан/разбан
  (с защитой последнего админа и удалением сессий), история сообщений.
- **`RatingService`** — оценка ответа автором вопроса (±10 к рейтингу,
  бан при рейтинге ≤ −100).
- **`ImageStorageService`** — валидация и сохранение картинок в `uploads/slops`,
  выдача файла по имени с защитой от path traversal.
- **`ProfileService`** — создание профиля и получение профиля по id
  (в текущем коде дублирует часть `UserService`, но оставлен как отдельный сервис).

---

## 5. Полезные замечания по текущему коду

1. **Авторизация не в Security.** `SecurityConfig` пропускает всё; реальная проверка —
   `UserService.getUserByToken()` / `requireStaff()`. Новые защищённые ручки нужно
   проверять вручную.
2. **`{id}` в `UserController` не проверяется.** `PATCH /{id}/email`,
   `PATCH /{id}/password`, `DELETE /{id}` работают с пользователем из токена,
   а `id` в пути игнорируют.
3. **`GET /api/slops/all`** возвращает то же, что `/my` — вероятно, недоделанный
   или лишний эндпоинт.
4. **`rate` возвращает ключ `massage`** вместо `message` — фронт должен учитывать
   это имя, либо стоит исправить на `message`.
5. **`DatabaseBootstrap` — временная страховка.** При развитии схемы лучше перейти
   на миграции (Flyway/Liquibase), иначе `ddl-auto=update` и ручные `ALTER`
   продолжат расходиться.
6. **Секреты БД лежат в `application.properties`.** Для прода лучше выносить
   в переменные окружения/секреты (в Docker они уже переопределяются).
