# Search typeahead system

A search autocomplete system: suggests popular search queries by prefix,
accepts search submissions, ranks results by historical popularity and
recency, and distributes its cache layer across multiple Redis nodes
using consistent hashing.

![Architecture](docs/architecture.png.png)

## Stack

| Layer | Technology |
|---|---|
| Frontend | React (Vite) |
| Backend | Spring Boot 4.1.0, Java 21 |
| Database | PostgreSQL 16 |
| Cache | Redis 7 (3 nodes) |
| Infra | Docker Compose |

## Documentation

| Doc | Covers |
|---|---|
| [`docs/hld.md`](docs/hld.md) | High-level design: component responsibilities, the major design decisions (cache-aside + consistent hashing, async batch writer, trending formula), and what was deliberately left out of scope |
| [`docs/api.md`](docs/api.md) | Full API reference — every endpoint, request/response shapes, behavior notes |
| [`docs/cache_design.md`](docs/cache_design.md) | Why cache-aside, why consistent hashing with virtual nodes instead of `hash % N`, TTL + invalidation strategy |
| [`docs/database.md`](docs/database.md) | Schema, indexing strategy (and why `text_pattern_ops` is required), the bulk-`COPY` ingestion design |
| [`docs/performance_report.md`](docs/performance_report.md) | Load test methodology and results: cache hit rate, write-reduction ratio, latency percentiles, consistent-hashing evidence |

This README covers setup only. Design rationale lives in the docs above
— start with `hld.md` if you want the full picture in one place.

## Prerequisites

- Java 21
- Maven 3.8+
- Docker + Docker Compose
- Node.js 18+ (for the frontend)
- Python 3 + `pip install requests` (for the load test script only)

## Setup

### 1. Start infrastructure

```bash
docker compose up -d
docker ps   # confirm postgres, redis1, redis2, redis3 are all "Up"
```

If containers were previously created with different credentials than
what's in `docker-compose.yml` (Postgres only applies
`POSTGRES_PASSWORD` on first init of an empty volume — it's ignored on
restart if the volume already has data), wipe and recreate:
```bash
docker compose down -v   # -v removes the data volume — only do this on a fresh setup
docker compose up -d
```

### 2. Start the backend (creates the schema)

```bash
cd backend
mvn spring-boot:run
```
On first run against an empty database, Hibernate creates the
`search_queries` table automatically. Stop the app once startup
completes (`Started BackendApplication...` in the logs).

### 3. Add the prefix-search index

Hibernate creates the table but not this index — see `docs/database.md`
for why `text_pattern_ops` is required for `/suggest`'s `LIKE 'prefix%'`
queries to use an index scan instead of a full table scan.

```bash
psql -h localhost -p 5433 -U admin -d typeahead
```
```sql
CREATE INDEX IF NOT EXISTS idx_search_queries_prefix
    ON search_queries (query text_pattern_ops);
CREATE INDEX IF NOT EXISTS idx_search_queries_total_count
    ON search_queries (total_count DESC);
```

### 4. Ingest the dataset

Dataset: AOL Search Query Dataset (`user-ct-test-collection-02.txt`),
~3.6M raw rows, aggregated down to roughly 1.24M unique queries.

```bash
mvn compile exec:java
```

Runs as a standalone tool, independent of the Spring application
lifecycle (see `docs/database.md` for why `CommandLineRunner` was tried
first and rejected). It streams the file once, aggregates counts,
filters out explicit-content queries (raw search logs from a real
population are unfiltered — see `DatasetIngestor.java`'s
`BLOCKED_TERMS` filter), and bulk-loads the result via PostgreSQL
`COPY`. End-to-end: under a minute for the full dataset.

### 5. Start the backend again

```bash
mvn spring-boot:run
```

### 6. Start the frontend

```bash
cd frontend
npm install
npm run dev
```

Open the printed `localhost:5173` URL. The dev server proxies API
calls to the backend on `localhost:8080` (see `frontend/vite.config.js`).

## Quick smoke test

```bash
curl "http://localhost:8080/suggest?q=car"
curl "http://localhost:8080/cache/debug?prefix=car"
curl -X POST http://localhost:8080/search -H "Content-Type: application/json" -d '{"query":"car"}'
curl "http://localhost:8080/trending"
curl "http://localhost:8080/metrics/report"
```

## Running the load test

```bash
cd scripts
pip install requests --break-system-packages
python3 load_test.py
```

Runs in four phases (cache warmup, write pressure, invalidation
evidence, combined sustained load) rather than one interleaved run, so
each metric has an isolated, explainable cause rather than one mixed
number. See `docs/performance_report.md` for a write-up of an actual
run's results, and the methodology section there for why it's phased
this way.

## Known limitations

- The dataset's `-` token (AOL's placeholder for empty/redacted queries)
  is not filtered and may rank highly by total count.
- The explicit-content filter applied during ingestion is a small,
  illustrative word-boundary blocklist — sufficient to keep the demo
  clean, not a production content-moderation system. It has known
  false positives on terms that double as ordinary words or names
  (e.g. it blocks "moby dick"). See the filter's docstring in
  `DatasetIngestor.java` for the full trade-off discussion.
- `TrendingService` scores recently-searched rows in the application
  layer rather than in SQL or a materialized view — adequate at this
  project's scale, noted as the natural next step in `database.md`.
- `recent_count` accumulates without ever resetting; the trending
  formula's time-decay term is what prevents permanent over-ranking,
  not a separate windowing/reset mechanism — see `hld.md`.
- The search-count buffer is in-memory only; an application crash
  between a search submission and the next scheduled flush loses that
  increment. Accepted trade-off, discussed in `hld.md`.
