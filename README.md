# Product inventory

Import product stock from an Excel file and see it in a sortable, paged table with totals and stock age.

Java 27, Spring Boot 4.2, Apache POI 6, PostgreSQL 18, Angular 22.

![The inventory table with totals above it](docs/dashboard.png)

## Live demo

https://stock-import.onrender.com

It runs on Render's free plan, set up by `render.yaml`. After 15 idle minutes the backend sleeps, so the next request can take a minute or more. The demo has no login and its data is shared by everyone who visits, so the samples may already be imported. To fit the plan's 512 MB of memory, it accepts at most 10,000 rows and 10 MB of unzipped content per file. The database expires around 29 January 2027.

## Run

Only Docker is needed.

```sh
docker compose up --build
```

Open http://localhost:8080, then use **Import data** or drag a file onto the page. Try these from `frontend/public/samples/`, in this order:

1. `inventory-valid.xlsx` (also under **Sample files** on the page, with a blank template): 36 rows, all accepted, some with formulas
2. `inventory-with-errors.xlsx`: 6 rows are imported, 9 are rejected for different reasons, and 1 is already in the inventory

Optional settings, as environment variables or in a `.env` file:

| Variable | Default | Purpose |
|---|---|---|
| `APP_PORT` | `8080` | Port on your machine |
| `APP_TIMEZONE` | `UTC` | Decides which day is "today" for stock age, e.g. `Asia/Kolkata` |
| `IMPORT_MAX_ROWS` | `50000` | Most rows in one file. 50,000 rows need 1 GB of memory for the backend. The limit on unzipped content follows it: 1 MB per 1,000 rows, and at least 10 MB |
| `DB_PASSWORD` | `inventory` | Only applied when the database is first created |

`docker compose down` keeps the data. Add `-v` to delete it.

## Import rules

The whole file is rejected if it is not an Excel workbook (judged by content, not file name), is larger than 10 MB, has more than 50,000 rows or 50 MB of unzipped content, is password-protected, has no data rows, or lacks one of the six columns. Only the first sheet is read. Columns can be in any order.

Otherwise valid rows are saved, and each rejected row is listed with its Excel row number, column and reason.

| Column | Accepted |
|---|---|
| Product SKU, Product Name, Category | Any text. Required. |
| Purchase Date | `yyyy-MM-dd`, `dd/MM/yyyy`, `dd-MM-yyyy`, `dd-MMM-yyyy`, or an Excel date. From 1900 up to today. |
| Unit Price | Zero or more, rounded to 2 decimals. Text such as `$1,200.50` also works. Other currencies are rejected. |
| Quantity | Whole number, zero or more, without a currency symbol |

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

## Tests

From `backend/`, run `mvn test` for unit tests (`*Test`) or `mvn clean verify` for both suites. Integration tests (`*IT`) use a shared PostgreSQL 18 container managed by Spring Boot and Testcontainers. Docker is required only for integration tests. Controller tests start the server on a random port and use `RestTestClient` to upload temporary Excel files and check HTTP responses.

```sh
docker run --rm -v "$PWD/backend:/app" -w /app \
  -v /var/run/docker.sock:/var/run/docker.sock \
  --add-host=host.docker.internal:host-gateway \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  maven:3.10-amazoncorretto-27 mvn clean verify
```

JaCoCo combines both backend suites in `backend/target/site/jacoco/index.html`. Verification requires at least 95.1% line and branch coverage across the backend. Use a clean build to discard previous coverage data.

The frontend tests run on a copy, so your own `node_modules` stays as it is.

```sh
docker run --rm -v "$PWD/frontend:/src:ro" node:24-slim sh -c \
  "mkdir /app && cd /src && tar --exclude=node_modules -cf - . | tar -xf - -C /app && cd /app && npm ci && npx ng test --watch=false"
```

The browser tests need Node on your machine and an empty database, so they use a separate copy of the application on port 8090.

```sh
APP_PORT=8090 docker compose -p inventory-e2e up --build -d
cd e2e && npm ci && npx playwright install chromium && npm test
docker compose -p inventory-e2e down -v
```
