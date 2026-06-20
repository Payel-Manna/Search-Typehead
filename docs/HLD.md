# High-level design

## Problem

Build a search typeahead system: given a prefix, return up to 10
suggestions ranked by popularity; accept search submissions and reflect
them in future rankings; serve suggestions with low latency via a
distributed cache; rank a separate trending view by recency as well as
historical popularity; reduce write load on the primary data store via
batching.

## System overview

```
React frontend
      │  GET /suggest, POST /search, GET /trending
      ▼
Spring Boot backend
      │
      ├── Cache router ── consistent hash ring ── Redis (3 nodes)
      │         │ on miss
      │         ▼
      ├── PostgreSQL (search_queries table)
      │
      ├── Search count buffer ── batch writer (5s flush) ──┐
      │                                                      ▼
      │                                          PostgreSQL UPDATE/INSERT
      │                                                      │
      │                                          cache invalidation for
      │                                          affected prefixes
      │
      └── Trending service ── time-decayed scoring over search_queries
```

Full component diagram: see the architecture diagram exported alongside
this document (`architecture.png`), or regenerate it from the project's
design notes.

## Component responsibilities

| Component | Responsibility |
|---|---|
| React frontend | Debounced search input, suggestion dropdown, trending panel, keyboard navigation |
| Suggestion controller/service | Serves `/suggest`; cache-aside read path with Postgres fallback |
| Cache router | Routes a prefix to the Redis node that owns it, via consistent hashing |
| Search controller | Serves `/search`; writes to an in-memory buffer, never directly to Postgres |
| Batch writer | Periodically flushes the buffer to Postgres; invalidates affected cache entries |
| Trending service | Computes a time-decayed ranking over recently-searched queries |
| Metrics registry | Tracks cache hit rate, DB read/write counts, latency percentiles |
| Dataset ingestor | One-time bulk load of the AOL dataset via Postgres `COPY` |

Detailed rationale for the cache layer is in `cache_design.md`; for the
schema and ingestion strategy, in `database.md`; for the exact API
contracts, in `api.md`. This document focuses on the cross-cutting
design decisions that tie those pieces together.

## Design decision: cache-aside with consistent hashing

Summarized here; full detail in `cache_design.md`. The short version:
suggestion reads vastly outnumber the writes that would invalidate
them, so cache-aside (populate on miss, never write-through) is the
right pattern. Three Redis nodes are sharded via consistent hashing
with virtual nodes, so that adding or removing a node only reshuffles
the keys that node owned — not the entire keyspace — which is the
actual point of using consistent hashing instead of `hash % N`.

## Design decision: asynchronous batch writer for search submissions

`POST /search` does not write to PostgreSQL synchronously. Instead:

1. The request increments a counter in a thread-safe in-memory buffer
   (`ConcurrentHashMap<String, LongAdder>`), keyed by the normalized
   query text, and returns immediately.
2. A scheduled background task flushes the buffer to PostgreSQL every
   5 seconds: for each query accumulated since the last flush, it runs
   one `UPDATE` (or `INSERT` if the query is new) — regardless of how
   many individual search requests for that query arrived in the
   interval.

**Why `LongAdder` instead of `AtomicLong`** for the per-query counter:
under concurrent writes from many request threads, `AtomicLong`
serializes every increment through a single compare-and-swap on one
memory location — which becomes a contention point specifically for
the most popular queries, i.e. exactly the ones under the most load.
`LongAdder` internally stripes the counter across multiple memory
cells under contention, trading a small amount of memory for
significantly better write throughput; the cost of summing the stripes
is paid once per flush (every 5 seconds), not once per increment.

**Why a fixed time interval rather than a size-triggered flush**: a
fixed interval gives a predictable staleness bound (search counts are
at most ~5 seconds stale) regardless of traffic volume. A pure
size-trigger (e.g. "flush every 1000 increments") would mean low-traffic
periods might never flush at all, which is the wrong behavior for a
system where staleness should be time-bounded, not volume-bounded.

**Failure trade-off, stated explicitly**: if the application crashes
between a search submission being buffered and the next scheduled
flush, that increment is lost — it exists only in memory, never
persisted. This is an accepted trade-off for this assignment's scope:
the alternative (a durable queue or write-ahead log for buffered counts)
would eliminate the loss window at the cost of meaningfully more
infrastructure for a popularity-ranking signal, where losing a handful
of increments during a crash is a cosmetic ranking blip, not a
correctness violation a user would ever notice. A production system
with stricter durability requirements would back this buffer with a
persistent queue (e.g. Kafka) instead of a bare in-memory map.

## Design decision: trending score formula

```
score = (recent_count × 5 + total_count × 1) / (hours_since_last_search + 2)^1.5
```

**How recent activity is tracked**: `recent_count` is incremented
alongside `total_count` on every batch-writer flush; `last_searched` is
updated to the current timestamp on every flush as well.

**How recency affects ranking**: the numerator weights `recent_count`
five times more heavily than `total_count`, so a query with a burst of
current activity outranks a query that is merely historically popular
but currently cold — that weighting is what makes the score measure
"trending" rather than "popular."

**How permanent over-ranking is avoided**: the denominator is an
age-based decay term. As `hours_since_last_search` grows, the score
shrinks — by design, raised to the 1.5 power so the decay accelerates
rather than staying linear. A query that spiked once and then went
cold drops out of the trending ranking within hours, even though its
underlying `recent_count` value is never reset to zero. The decay lives
in the score's denominator, not in a separate reset mechanism — a
query's raw counters keep growing, but their *contribution to the
ranking* fades with time since last activity. The `+2` constant in the
denominator prevents the score from spiking toward infinity for a
query searched only seconds ago, which would otherwise let a single
very recent search dominate the ranking on noise alone.

**Trade-offs**: this formula is evaluated in the application layer
(see "known limitation" in `database.md`) rather than in SQL, trading
query-engine efficiency for implementation simplicity at this dataset's
current scale. It also does not implement a separate recency window or
periodic reset of `recent_count` — the time-decay term alone is treated
as sufficient for this assignment's scope; a fuller system might add a
nightly job resetting `recent_count` to represent "activity since the
last reset window" rather than a forever-growing total.

**How the cache is invalidated when rankings change**: see
`cache_design.md` — every batch-writer flush invalidates the cached
`/suggest` entry for every prefix of the submitted query, so a changed
ranking is reflected on the very next read after the flush rather than
waiting out the cache's TTL.

## Design decision: dataset ingestion as a standalone tool

See `database.md` for the full mechanism (bulk `COPY`, not row-by-row
`INSERT`). The key high-level point: ingestion is intentionally
decoupled from the Spring application's lifecycle — it's a one-time
operational task invoked deliberately (`mvn compile exec:java`), not
something that runs on every application startup. Tying a multi-million-
row bulk load to `CommandLineRunner` means every dev-loop restart risks
re-triggering it, which is both slow and the wrong mental model for what
is fundamentally a one-time data migration step.

## What was deliberately left out of scope

- **Redis Cluster mode** — sharding is implemented at the application
  layer via consistent hashing instead, since the assignment's actual
  point is demonstrating that algorithm, not configuring a managed
  cluster product.
- **A durable queue backing the search-count buffer** — accepted
  data-loss-on-crash trade-off, discussed above.
- **SQL-side or materialized-view trending computation** — the current
  in-application scoring is adequate at this dataset's live-traffic
  scale; noted as the natural next step rather than implemented.
- **Authentication/authorization** — out of scope for a search
  typeahead backend exercise; all endpoints are open.