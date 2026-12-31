# Product inventory

[![CI](https://github.com/jaypal740/product-inventory-management/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/jaypal740/product-inventory-management/actions/workflows/ci.yml)

Import product stock from an Excel file and see it in a sortable, paged table with totals and stock age.

Java 27, Spring Boot 4.2, Apache POI 6, PostgreSQL 18, Angular 22.

![Inventory after importing the valid sample workbook](docs/dashboard.png)

The sample contains 32 products across 36 stock entries. Stock age changes daily.

## Hosted demo

The [hosted application](https://stock-import.onrender.com/) uses a shared database. If the API is unavailable, [run the demo locally](#run-with-docker-compose).

Use sample data only. Anyone can view uploaded data. The first request after inactivity can take over a minute. If it times out, wait a moment and select **Retry**. The [Render configuration](render.yaml) limits each workbook to 10,000 rows and 10 MB of uncompressed content.

## Run with Docker Compose

From the repository root, run the following command with Docker Compose installed.

```sh
docker compose up --build
```

Open [the inventory](http://localhost:8080/inventory), then use **Import data** or drag a file onto the page. Try these from `frontend/public/samples/`, in this order:

1. `inventory-valid.xlsx` (also under **Sample files** on the page, with a blank template): 36 rows, all accepted, some with formulas
2. `inventory-with-errors.xlsx`: 6 rows are imported, 9 are rejected for different reasons, and 1 is already in the inventory

### Configuration

Defaults work for local use. To override them, copy [.env.example](.env.example) to `.env` in the repository root or set shell environment variables before starting Compose. Keep real credentials out of Git. Angular uses relative `/api` URLs and needs no credentials or separate environment file.

| Variable | Default | Purpose |
|---|---|---|
| `APP_PORT` | `8080` | Port on your machine |
| `APP_TIMEZONE` | `UTC` | Decides which day is "today" for stock age, e.g. `Asia/Kolkata` |
| `IMPORT_MAX_ROWS` | `50000` | Most rows in one file. 50,000 rows need 1 GB of memory for the backend. The limit on unzipped content follows it: 1 MB per 1,000 rows, and at least 10 MB |
| `DB_PASSWORD` | `inventory` | Used by Spring Boot and PostgreSQL. Changing this setting alone does not update the password in an existing database. |

`docker compose down` keeps the database volume.

## Local development

Use Java 27, Maven, PostgreSQL 18 and Node.js 24. Stop the Compose stack first if it already uses port 8080.

1. Create a local PostgreSQL database named `inventory` owned by the `inventory` role. The default local password is `inventory`. The Compose database has no published host port.
2. In `backend/`, run `mvn spring-boot:run`. Flyway creates the schema. Check [backend health](http://localhost:8080/actuator/health).
3. In a second terminal, run `npm ci` and `npm start` from `frontend/`. Open [the Angular dev server](http://localhost:4200/inventory).

When running Spring Boot directly, set environment variables in your shell or IDE. Maven does not load the Compose `.env` file. [Backend configuration](backend/src/main/resources/application.properties) defaults to `DB_HOST=localhost`, `DB_PORT=5432`, `DB_NAME=inventory`, `DB_USER=inventory`, `DB_PASSWORD=inventory` and `IMPORT_MAX_ROWS=50000`. If you change `SERVER_PORT` from 8080, update the Angular [development proxy](frontend/proxy.conf.json) and restart the dev server.

The inventory URL preserves search, category, sort and pagination. Page numbers start at 1 in the browser and 0 in the API. The client reuses up to 20 recent product pages for 30 seconds. An import that adds rows or a lost upload response clears the cache. Refresh to fetch changes made by another user.

## Import rules

The file picker and drag-and-drop accept nonempty `.xls` and `.xlsx` files up to 10 MB. The backend checks the workbook contents independently.

With the default local limits, the whole file is rejected if it is not an Excel workbook (judged by content, not file name), is larger than 10 MB, has more than 50,000 rows or 50 MB of unzipped content, is password-protected, has no data rows, or lacks one of the six columns. Only the first sheet is read. Columns can be in any order.

Otherwise valid rows are saved, and each rejected row is listed with its Excel row number, column and reason.

| Column | Accepted |
|---|---|
| Product SKU, Product Name, Category | Required text. Maximum lengths are 64, 255 and 100 characters respectively. |
| Purchase Date | `yyyy-MM-dd`, `dd/MM/yyyy`, `dd-MM-yyyy`, `dd-MMM-yyyy`, or an Excel date. From 1900 up to today. |
| Unit Price | 0 to 9,999,999,999.99 USD inclusive. The importer checks the range before rounding to two decimal places. Text such as `$1,200.50` also works. |
| Quantity | Whole number from 0 to 2,147,483,647 inclusive, without a currency symbol |

**Duplicates.** SKU + Purchase Date is unique. If a file repeats a pair, the first valid row is kept and the others are rejected. A row that an earlier import stored is skipped, reported separately, and the stored values stay unchanged. The database enforces the rule too, so simultaneous uploads cannot store a pair twice.

**Formulas** are evaluated on import and work in the data rows of any column. The row is rejected if the result is an Excel error such as `#DIV/0!`, or if the formula refers to itself, links to another workbook, or uses a function POI does not support. Rows whose formulas all return an empty text are skipped. Workbooks that use the 1904 date system can be imported, but not their formulas, because POI would get the dates wrong.

## Assumptions

- **The totals cover the whole inventory**, also while the table is filtered.
- **Total products** counts distinct SKUs. The number of stock entries is shown beneath it, because one SKU can have several purchase dates.
- **Average stock age** is a plain average over entries, not weighted by quantity.
- **SKUs are case-sensitive:** `ab-1` and `AB-1` are different products. Extra and non-breaking spaces are ignored.
- **Slash dates are day first:** `03/04/2026` is 3 April.
- **All prices are in one currency**, shown as USD, because the file has no currency column. A price marked in another currency, by a typed symbol or by the cell's format, is rejected.

## API

Open [Swagger UI](http://localhost:8080/api/swagger-ui/index.html) to try the endpoints or download the [OpenAPI specification](http://localhost:8080/api/openapi). To test an import, expand `POST /api/imports`, select **Try it out**, and choose a workbook from `frontend/public/samples/`. The upload writes to the inventory. Repeating the same file lists existing purchases under `alreadyImported`.

| Endpoint | |
|---|---|
| `POST /api/imports` | Multipart upload, field `file` |
| `GET /api/products?page=0&size=10&sort=unitPrice,desc` | One page of entries. `search` (part of the SKU or name) and `category` are optional, with limits of 255 and 100 characters respectively |
| `GET /api/products/categories` | Category names for the filter |
| `GET /api/products/summary` | The three totals |

Rejected requests return `application/problem+json` with the reason in `detail`. A readable workbook with invalid rows returns HTTP 200. Check `rejected` and `errors` for row-level feedback.

### Import behavior

The reader opens one workbook at a time per application instance to limit memory use. Parsing finishes before the write transaction starts. The Spring Data repository submits the validated purchases in one PostgreSQL statement. It processes keys in a consistent order and uses `ON CONFLICT DO NOTHING` to keep existing purchases unchanged. Unrelated purchases can commit independently.

Import logs include row counts and elapsed milliseconds. For a local timing check, start with new SKU and purchase date pairs, then repeat the same workbook to measure duplicate handling separately.

## Database migrations

Add SQL files under `backend/src/main/resources/db/migration` using `VyyyyMMddHHmmss__description.sql` with a UTC timestamp. Keep applied migrations unchanged. Flyway validates their checksums at startup. Make corrections in a new migration.

For databases that previously applied `V1__create_product.sql`, stop the old backend and run [the one-time history update](backend/scripts/align_flyway_history.sql) against the inventory database before starting the new version. It checks the original checksum and updates only the version and script name. Skip this step for new databases.

## Deploy on Render

1. Check the [migration instructions](#database-migrations) before upgrading an existing database.
2. Sync [render.yaml](render.yaml) with the Render Blueprint. Confirm that the static site's `/api/*` rewrite points to the deployed API and that `/inventory` rewrites to `/index.html`.
3. Check `/actuator/health` on the backend for `UP`. On the frontend, confirm that `/api/products/summary` returns JSON and `/api/openapi` returns the API specification.
4. Open `/inventory` directly, then refresh it. Both requests should load the dashboard.

## Tests

### Backend

From `backend/`, run `mvn test` for unit tests (`*Test`) or `mvn clean verify` for both suites. Integration tests (`*IT`) use a shared PostgreSQL 18 container managed by Spring Boot and Testcontainers. Docker is required only for integration tests. Controller tests start the server on a random port and use `RestTestClient` to upload temporary Excel files and check HTTP responses.

Alternatively, run Maven in Docker from the repository root using a POSIX shell.

```sh
docker run --rm -v "$PWD/backend:/app" -w /app \
  -v /var/run/docker.sock:/var/run/docker.sock \
  --add-host=host.docker.internal:host-gateway \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  maven:3.10-amazoncorretto-27 mvn clean verify
```

JaCoCo combines both backend suites in `backend/target/site/jacoco/index.html`. Verification requires at least 95.1% line and branch coverage across the backend. Use a clean build to discard previous coverage data.

### Frontend

Run these commands from `frontend/` with Node.js 24.

```sh
npm ci
npm run format:check
npm run lint
npm run test:coverage
npm run build
```

Use `npm run format` to apply Prettier and `npm test` for watch mode. CI requires at least 95% coverage for lines, branches, functions and statements.

Vitest runs unit tests and Angular component tests. The inventory suites cover browsing, uploads, loading and error recovery separately. Angular's HTTP testing controller checks the requests without a running API. To focus on uploads, run `npm test -- --include="**/inventory-upload.spec.ts" --watch=false`.

### Browser tests

Playwright imports workbooks into an empty database. Use a separate Compose project on port 8090. From the repository root in a POSIX shell, run the following commands. The last command removes the test database.

```sh
APP_PORT=8090 docker compose -p inventory-e2e up --build --detach --wait
(cd e2e && npm ci && npx playwright install chromium && npm test)
docker compose -p inventory-e2e down -v
```
