# error-alert-spring-boot-starter

Spring Boot starter: ошибки из лога приложения приходят уведомлением в Telegram или обрабатываются твоей логикой.
Подключил зависимость, задал токен бота и чат — готово, в коде ничего менять не нужно.

```
🔴 orders · prod
ERROR c.e.o.OrderService

Order 42 failed

IllegalStateException: payment declined
↳ SocketTimeoutException: Read timed out
  at com.example.order.PaymentClient.charge(PaymentClient.java:57)
  at com.example.order.OrderService.pay(OrderService.java:31)
  … ещё 84 стр.

🕒 2026-12-13 10:15:42 UTC · 🖥 web-1 · 🧵 http-nio-8080-exec-3
requestId=r-1, userId=7
```

## Как работает

- При старте на корневой логгер Logback вешается appender. Твой `logback-spring.xml` не меняется, файлы логов не читаются.
- Каждый `log.error(...)` (или WARN, если настроить) кладётся в очередь, и вызывающий код сразу идёт дальше. Отправкой занимается отдельный фоновый поток, так что медленный Telegram не тормозит запросы.
- **Склейка повторов.** Первая ошибка приходит сразу. Если та же ошибка повторяется в течение окна (10 минут), в конце окна приходит одна сводка «🔁 Повторилось ещё 57 раз». Одной и той же считается ошибка с тем же логгером, той же строкой лога (до подстановки `{}`), тем же исключением и тем же местом в коде.
- **Лимит в минуту** (20 по умолчанию). Лишние уведомления не отправляются, а приходят одной строкой «не отправлено N». Чат не утонет, и Telegram не ответит 429.
- **Падение при старте.** Если приложение не поднялось (контекст упал), придёт отдельное уведомление «Приложение не запустилось».
- **Остановка.** Перед выключением отправляется всё, что осталось в очереди, и сводки по повторам.
- **Сбой Telegram.** Ошибка отправки пишется в лог как WARN и нового уведомления не порождает, так что зацикливания не будет.
- Работает на Spring Boot 3.2+ и 4.x, Java 17+, с Logback (он в Spring Boot по умолчанию).

## Подключение

Пакет публикуется в GitHub Packages. Скачивать оттуда можно только с GitHub-токеном, даже из публичного репо:
нужен classic personal access token со scope `read:packages`.

**1. Репозиторий и зависимость в `pom.xml`:**

```xml
<repositories>
    <repository>
        <id>github-error-alert</id>
        <url>https://maven.pkg.github.com/yanisderbikov/error-alert-spring-boot-starter</url>
    </repository>
</repositories>

<dependency>
    <groupId>com.github.yanisderbikov</groupId>
    <artifactId>error-alert-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

**2. Токен в `~/.m2/settings.xml`** (id сервера должен совпадать с id репозитория):

```xml
<settings>
    <servers>
        <server>
            <id>github-error-alert</id>
            <username>${env.GITHUB_ACTOR}</username>
            <password>${env.GITHUB_PACKAGES_TOKEN}</password>
        </server>
    </servers>
</settings>
```

Локально задай переменные `GITHUB_ACTOR` (логин) и `GITHUB_PACKAGES_TOKEN` (токен) или впиши значения прямо в файл.

**3. В Docker/Railway** положи такой же `settings.xml` в репозиторий сервиса (без токена, только `${env...}`),
и передай переменные как build args:

```dockerfile
ARG GITHUB_ACTOR
ARG GITHUB_PACKAGES_TOKEN
COPY settings.xml /root/.m2/settings.xml
RUN mvn -B package -DskipTests
```

В Railway переменные сервиса автоматически доступны как build args, если они объявлены через `ARG`.

**В GitHub Actions сервиса** достаточно встроенного токена, если пакету дан доступ к этому репозиторию
(Package settings → Manage Actions access):

```yaml
- uses: actions/setup-java@v4
  with:
    distribution: temurin
    java-version: '21'
    server-id: github-error-alert
- run: mvn -B verify
  env:
    GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}
```

(`setup-java` с `server-id` сам пишет settings.xml с `GITHUB_ACTOR` и `GITHUB_TOKEN`.)

## Настройка

Достаточно двух переменных окружения, их удобно задать в Railway или Docker:

```
ERROR_ALERT_TELEGRAM_BOT_TOKEN=123456:ABC...
ERROR_ALERT_TELEGRAM_CHAT_ID=-1001234567890
```

Пока они не заданы (например, локально), стартер ничего не делает. Пустая переменная тоже считается «не задано».

Бот должен быть участником чата, а в канале — администратором. Чтобы узнать id чата, добавь бота в чат, напиши
в него что-нибудь и открой `https://api.telegram.org/bot<токен>/getUpdates`.

Все настройки со значениями по умолчанию:

```yaml
error-alert:
  enabled: true
  application-name: ${spring.application.name}   # заголовок уведомления
  environment:                    # prod / dev; по умолчанию — активные профили
  min-level: ERROR                # или WARN
  dedup-window: 10m               # 0 — без склейки
  max-alerts-per-minute: 20       # 0 — без лимита
  queue-capacity: 1000
  shutdown-timeout: 10s
  notify-startup-failure: true
  ignored-loggers:                # префиксы логгеров
    - org.apache.catalina.connector
  ignored-exceptions:             # точные имена классов, проверяется вся цепочка причин
    - org.springframework.web.context.request.async.AsyncRequestNotUsableException
  telegram:
    enabled: true
    bot-token:
    chat-id:                      # несколько — через запятую
    message-thread-id:            # тема в чате с темами
    disable-notification: false   # без звука
    max-stack-trace-lines: 25
    time-zone: UTC
    timeout: 10s
    api-url: https://api.telegram.org
```

## Своя логика

**Свой обработчик.** Объяви бин, и он будет вызываться для каждой ошибки вместе с Telegram:

```java
@Bean
ErrorAlertHandler saveToDb(IncidentRepository incidents) {
    return event -> incidents.save(new Incident(event.loggerName(), event.message(), event.timestamp()));
}
```

Обработчик получает `ErrorEvent`, в котором есть: приложение, окружение, хост, уровень, логгер, поток, сообщение,
исключение (класс, сообщение, корневая причина, стектрейс), MDC, отпечаток и, для сводки, `repeats()`.
Чтобы отключить Telegram и оставить только свои обработчики, задай `error-alert.telegram.enabled=false`.

**Фильтр.** Если хотя бы один фильтр вернул `false`, уведомления не будет:

```java
@Bean
ErrorEventFilter skipClientAborts() {
    return event -> !(event.hasException()
            && event.exception().rootCauseClassName().equals("org.apache.catalina.connector.ClientAbortException"));
}
```

**Точечно в коде.** Ошибка попадёт в лог, но уведомления не будет:

```java
log.error(ErrorAlertMarkers.NO_ALERT, "Клиент прислал мусор: {}", body);
```

**Свой вид сообщения.** Объяви бин `TelegramMessageFormatter`, он заменит стандартный. Формат — HTML Telegram,
не больше 4096 видимых символов; для экранирования есть `TelegramHtml.escape(...)`.

## Выпуск версии

```bash
git tag v0.2.0 && git push origin v0.2.0
```

CI прогонит тесты на Spring Boot 3.2, 3.5 и 4.0 и опубликует пакет версии `0.2.0` (без `v`) в GitHub Packages.
Номер версии в `pom.xml` при этом менять не нужно: его берёт из тега CI.
