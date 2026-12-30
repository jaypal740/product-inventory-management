# Product inventory

Import product stock from an Excel file and see it in a sortable, paged table with totals and stock age.

Java 27, Spring Boot 4.2, Apache POI 6, PostgreSQL 18, Angular 22.

## Run

Only Docker is needed.

```sh
docker compose up --build
```

Open http://localhost:8080 and import a file from `samples/`:

- `inventory-valid.xlsx`: 36 rows, all accepted, some with formulas
- `inventory-with-errors.xlsx`: 16 rows, one for each kind of problem the import reports

Optional settings, as environment variables or in a `.env` file:

| Variable | Default | Purpose |
|---|---|---|
| `APP_PORT` | `8080` | Port on your machine |
| `APP_TIMEZONE` | `UTC` | Decides which day is "today" for stock age, e.g. `Asia/Kolkata` |
| `DB_PASSWORD` | `inventory` | Only applied when the database is first created |

`docker compose down` keeps the data. Add `-v` to delete it.

## Import rules

The whole file is rejected if it is not `.xlsx` or `.xls`, is larger than 10 MB, is password-protected, has no data rows, or lacks one of the six columns. Only the first sheet is read. Columns can be in any order.

Otherwise valid rows are saved, and each rejected row is listed with its Excel row number, column and reason.

| Column | Accepted |
|---|---|
| Product SKU, Product Name, Category | Any text. Required. |
| Purchase Date | `yyyy-MM-dd`, `dd/MM/yyyy`, `dd-MM-yyyy`, `dd-MMM-yyyy`, or an Excel date. Not in the future. |
| Unit Price | Zero or more, rounded to 2 decimals. Text such as `$1,200.50` also works. |
| Quantity | Whole number, zero or more |

**Duplicates.** SKU + Purchase Date is unique. Within a file the first valid row is kept. A row that was imported before is rejected and the stored one stays unchanged. The database enforces this too, so simultaneous uploads cannot store a pair twice.

**Formulas** are evaluated on import and work in any column. The row is rejected if the result is an Excel error such as `#DIV/0!`, or if the formula refers to itself, links to another workbook, or uses a function POI does not support.

## Assumptions

- **Total products** counts distinct SKUs. The number of stock entries is shown beneath it, because one SKU can have several purchase dates.
- **Average stock age** is a plain average over entries, not weighted by quantity.
- **Slash dates are day first:** `03/04/2026` is 3 April.
- **All prices are in one currency**, shown as USD, because the file has no currency column. A currency symbol in the file is ignored.

## API

| Endpoint | |
|---|---|
| `POST /api/imports` | Multipart upload, field `file` |
| `GET /api/products?page=0&size=10&sort=unitPrice,desc` | One page of entries |
| `GET /api/products/summary` | The three totals |

Errors are returned as `application/problem+json`.

## Tests

The backend tests start a PostgreSQL container, so they need access to the Docker socket.

```sh
docker run --rm -v "$PWD/backend:/app" -w /app \
  -v /var/run/docker.sock:/var/run/docker.sock \
  --add-host=host.docker.internal:host-gateway \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  maven:3.10-amazoncorretto-27 mvn test

docker run --rm -v "$PWD/frontend:/app" -w /app node:24-slim \
  sh -c "npm ci && npx ng test --watch=false"
```

With JDK 27, Maven and Node 24 installed, `mvn test` and `npm test` do the same.
