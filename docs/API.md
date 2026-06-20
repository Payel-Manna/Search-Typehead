# API reference

Base URL (local dev): `http://localhost:8080`

---

## `GET /suggest?q=<prefix>`

Returns up to 10 suggestions matching the given prefix, sorted by total
search count descending.

**Query parameters**

| Name | Type | Required | Notes |
|---|---|---|---|
| `q` | string | yes | The prefix to match. Case-insensitive; lowercased and trimmed server-side. |

**Behavior**

- Checks the cache first (see `cache_design.md` for routing). On a hit,
  returns the cached list with no database query.
- On a miss, queries PostgreSQL via a `LIKE 'prefix%'` index scan, returns
  the top 10 by `total_count`, and populates the cache for subsequent
  requests.
- Empty or whitespace-only `q` returns an empty array, not an error.
- A prefix with no matches returns an empty array.
- If the cache is unreachable, falls back to PostgreSQL transparently —
  the cache is a latency optimization, not a correctness dependency.

**Response** — `200 OK`
```json
[
  { "query": "car insurance", "count": 45210 },
  { "query": "car rental", "count": 38900 }
]
```

**Example**
```bash
curl "http://localhost:8080/suggest?q=car"
```

---

## `POST /search`

Records a search submission. Does not write to PostgreSQL synchronously
— see `cache_design.md` and `hld.md` for the batching mechanism. Returns
immediately once the submission is buffered.

**Request body**
```json
{ "query": "car insurance" }
```

**Response** — `200 OK`
```json
{ "message": "Searched" }
```

**Response** — `400 Bad Request` (empty or missing `query`)
```json
{ "message": "Query is required" }
```

**Behavior**

- The query is normalized (trimmed, lowercased) and incremented in an
  in-memory buffer.
- A background batch writer flushes buffered counts to PostgreSQL every
  5 seconds, collapsing repeated searches for the same query into a
  single database write per flush cycle.
- If the query doesn't exist yet in `search_queries`, the flush inserts
  it; if it exists, the flush increments its counters.
- The flush also invalidates any cached `/suggest` entries for every
  prefix of the submitted query, so stale rankings don't linger for the
  cache's full TTL.
- Because the write is asynchronous, a search submitted via this
  endpoint may take up to ~5 seconds to appear in `/suggest` or
  `/trending` results. This is a deliberate latency/consistency
  trade-off — see `hld.md`.

**Example**
```bash
curl -X POST http://localhost:8080/search \
  -H "Content-Type: application/json" \
  -d '{"query":"car insurance"}'
```

---

## `GET /cache/debug?prefix=<prefix>`

Shows which Redis node owns a given prefix (via consistent hashing) and
whether that prefix is currently cached.

**Query parameters**

| Name | Type | Required |
|---|---|---|
| `prefix` | string | yes |

**Response** — `200 OK`
```json
{
  "prefix": "car",
  "assignedNode": "redis3",
  "cacheHit": true,
  "cachedValue": "[{\"query\":\"car insurance\",\"count\":45210}, ...]"
}
```

`cachedValue` is `null` when `cacheHit` is `false`.

**Example**
```bash
curl "http://localhost:8080/cache/debug?prefix=car"
```

---

## `GET /trending`

Returns up to 10 queries ranked by a time-decayed trending score —
combining historical popularity with recency — rather than by raw
`total_count`. See `hld.md` for the scoring formula and rationale.

**Response** — `200 OK`
```json
[
  { "query": "car", "count": 135 },
  { "query": "cake decorating images", "count": 14 }
]
```

`count` here is each query's `total_count` (its all-time count), not the
trending score itself — the score is used only to determine ordering.

**Example**
```bash
curl "http://localhost:8080/trending"
```

---

## `GET /metrics/report`

Returns accumulated performance metrics since the last reset: cache hit
rate, database read/write counts, the write-reduction ratio achieved by
batching, and latency percentiles for `/suggest` and `/search`.

**Response** — `200 OK`
```json
{
  "cacheHits": 1820,
  "cacheMisses": 430,
  "cacheHitRate": 0.809,
  "dbReadCount": 430,
  "dbWriteCount": 47,
  "searchRequestsReceived": 800,
  "batchFlushCount": 12,
  "writeReductionRatio": 17.0,
  "suggestP50Ms": 3.2,
  "suggestP95Ms": 9.8,
  "suggestP99Ms": 14.1,
  "searchP50Ms": 1.1,
  "searchP95Ms": 2.4,
  "searchP99Ms": 3.0
}
```

**Example**
```bash
curl "http://localhost:8080/metrics/report"
```

---

## `POST /metrics/reset`

Clears all accumulated metrics counters and latency samples. Used before
a clean load-test run so results aren't mixed with prior traffic.

**Response** — `200 OK`, empty body.

**Example**
```bash
curl -X POST http://localhost:8080/metrics/reset
```