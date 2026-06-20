# Performance report

Generated from `scripts/load_test.py` run against the live backend
(Spring Boot + PostgreSQL + 3 Redis nodes, all via Docker Compose) with
the full ingested AOL dataset (1,244,476 unique queries).

Raw output saved alongside this report as `performance_report.json`.

## Methodology

The test runs in four phases rather than one combined run, so that
cache-hit-rate effects can be isolated from invalidation churn — each
phase answers a different question with its own clean before/after
signal, rather than one number that conflates several effects.

1. **Warmup** — `/suggest`-only traffic against known-popular prefixes.
   Measures cache-aside behavior in isolation.
2. **Write pressure** — `/search` submissions for known queries.
   Measures the batch writer's write-reduction effect.
3. **Invalidation evidence** — one probe request per prefix immediately
   after Phase 2's flush, followed by a larger wave on the same
   prefixes. Measures cache invalidation directly via a hit-rate
   before/after signature.
4. **Combined sustained load** — interleaved `/suggest` and `/search`
   traffic (80/20 split), approximating realistic production traffic
   shape. Measures the system's behavior under everything at once.

## Results

### Phase 1 — cache warmup (read-only)

| Metric | Value |
|---|---|
| Cache hit rate | 83.2% (1,497 hits / 303 misses) |
| DB reads | 303 |
| `/suggest` p50 | 0.29 ms |
| `/suggest` p95 | 3.09 ms |
| `/suggest` p99 | 10.43 ms |

With repeated traffic against a small set of popular prefixes, the
cache absorbs the large majority of reads after an initial warmup
period — only 303 of 1,800 total requests reached PostgreSQL. p95
latency of ~3ms confirms the cache-aside path is genuinely fast once
warm; the p99 tail (10.43ms) reflects the less-frequent cache misses
that still have to round-trip to Postgres.

### Phase 2 — write pressure (batch writer evidence)

| Metric | Value |
|---|---|
| Search requests received | 800 |
| Actual DB writes | 4 |
| Write reduction ratio | **200x** |
| `/search` p95 | 0.01 ms |

800 individual search submissions for a small set of repeated queries
were collapsed into exactly 4 database writes by the batch writer's
5-second flush cycle — one write per unique query, regardless of how
many times each was searched in the interval. This is the direct,
measured evidence for the assignment's batch-write requirement: the
primary data store sees a small constant number of writes per flush
interval, not one write per incoming request.

`/search` itself responds in fractions of a millisecond at all
percentiles, because the endpoint only increments an in-memory buffer
and returns — it never waits on a database round trip.

### Phase 3 — invalidation evidence

| Measurement | Hit rate |
|---|---|
| Immediately after Phase 2's flush | **0.0%** |
| After a refill wave on the same prefixes | **100.0%** |

This is the cleanest evidence in the report. A single probe request
per previously-searched prefix, taken right after the batch writer's
flush, shows a complete cache miss across the board — confirming that
the flush's invalidation step (clearing the cached `/suggest` entry
for every prefix of each newly-written query) actually executes and
takes effect immediately, not just on TTL expiry. A subsequent wave of
repeated requests on the same prefixes recovers to a 100% hit rate,
showing the cache self-heals via normal cache-aside repopulation
without any special-cased recovery logic.

### Phase 4 — combined sustained load

| Metric | Value |
|---|---|
| Cache hit rate | 71.2% (859 hits / 347 misses) |
| DB reads | 347 |
| DB writes | 8 |
| Search requests received | 294 |
| Write reduction ratio | 36.8x |
| `/suggest` p95 | 2.90 ms |
| `/search` p95 | 0.01 ms |

Under realistic mixed traffic (reads and writes interleaved, rather
than run in isolated phases), the hit rate settles modestly lower than
Phase 1's steady-state 83.2% — expected, since ongoing writes are
continuously invalidating a subset of cached prefixes throughout this
phase rather than only at one isolated point. The write-reduction
ratio (36.8x) is correspondingly lower than Phase 2's 200x, since this
phase mixes in long-tail prefixes that don't repeat as heavily as
Phase 2's tightly clustered query set. Both numbers are consistent
with, and explained by, the isolated phases above.

## Consistent hashing evidence

```
car        -> redis3
care       -> redis2
carpet     -> redis2
house      -> redis1
weather    -> redis2
abc        -> redis2
xyz        -> redis2
```

Each prefix consistently resolves to the same node across repeated
calls, confirming deterministic routing. With only 7 sample prefixes,
this is not a statistically meaningful sample of the distribution
across all 3 nodes — 6 of 7 happened to land on `redis2`/`redis3` here,
which is unsurprising at this sample size and not evidence of uneven
sharding. A larger sample (dozens to hundreds of distinct prefixes)
would be needed to make a defensible claim about even distribution
across nodes; what this evidence actually demonstrates is correctness
of the routing function (same key, same node, every time) rather than
balance.

## Summary

| Requirement | Evidence |
|---|---|
| Low-latency suggestions | p95 of 2.9–3.1 ms under cache-warm conditions |
| Cache hit rate | 71–83% depending on traffic pattern |
| Write reduction via batching | 36.8x (mixed traffic) to 200x (concentrated traffic) |
| Cache invalidation correctness | 0% → 100% hit-rate signature, directly measured |
| Consistent hashing correctness | Deterministic, stable routing confirmed |