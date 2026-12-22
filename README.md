# toolshop-api-tests

Автотесты для стенда Practice Software Testing (Java 17, Maven, TestNG, REST Assured, Selenium WebDriver):
- API: `https://api.practicesoftwaretesting.com`
- UI: `https://practicesoftwaretesting.com`

## Требования
- JDK 17+
- Maven 3.9+
- Chrome (или Edge/Firefox) для UI-теста

## Настройка
Скопируйте `.env.example` в `application-local.properties` (файл в `.gitignore`) и укажите пароли учётных записей стенда:
- `api.admin.email` / `api.admin.password`
- `api.user.email` / `api.user.password`
- при необходимости fallback-пользователи и настройки `ui.baseUrl`, `ui.browser`, `ui.headless`.

Те же значения можно передавать через `-D...` или переменные окружения (`API_ADMIN_PASSWORD`, `API_USER_PASSWORD` и т. д.).

## Запуск тестов
```bash
# Весь набор TestNG из testng.xml (API + UI)
mvn test

# Только API-тесты
mvn -Papi test

# Только UI-тест (TestNG)
mvn -Pui test

# Отдельный тестовый класс
mvn -Papi test -Dtest=CategoryResponseDeserializationTest
```

## Отчёты и скриншоты
- HTML-отчёт TestNG и XML-результаты: `target/surefire-reports/`
- Скриншоты при падении UI-теста: `artifacts/failure-screenshots/`

## Структура
- `src/main/java/com/example/pages/` — Page Object (`BasePage`, `HomePage` с `PageFactory`, `CatalogPage`, `ProductPage`).
- `src/main/java/com/example/support/` — конфиг, REST-клиент, менеджер токенов, ассерты, скриншоты.
- `src/main/java/com/example/support/ui/` — фабрика опций и драйвера, `ThreadLocal`-менеджер, TestNG listener.
- `src/main/java/com/example/*/` — POJO-модели запросов и ответов по доменам API.
- `src/test/java/com/example/` — API-тесты (REST Assured / `HttpClient` для SSE) и UI-тест (`StorefrontTestNg`).
- `testng.xml` — конфигурация TestNG suite.

## Известные проблемы внешнего стенда (`api.practicesoftwaretesting.com`)
Наблюдаются при реальном прогоне и не являются регрессией тестов:
- `GET /reports/customers-by-country`: в массиве ответа встречается запись с `"country": null`.
- `GET /reports/total-sales-of-years?years=abc`: возвращает HTML `500 Server Error` вместо `400`/`422`.
- `GET /invoices/guest`: возвращает `404 {"message":"Requested item not found"}` вместо `405`.
- `GET /messages?page=1` (`ContactsApiTest`): периодически возвращает `401 Unauthorized` на валидном токене/сессии.
- `PATCH /invoices/{id}` с `text/plain` / `PUT /invoices/{id}`: стенд принимает невалидный `Content-Type` (`200`) и строже валидирует billing-поля (`422`), а часть запросов падает по `404` при очистке/изменении shared-данных.
- `ConnectTimeout` / `Connection reset` / `Network is unreachable` к `api.practicesoftwaretesting.com:443`: сетевые обрывы самого стенда (для cleanup-методов добавлен `TestChecks.retryNetwork`).
