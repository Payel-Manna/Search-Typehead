# Cache design

## Why caching is needed here

`/suggest` is read-heavy by nature — every keystroke in a search box is a
potential request, even with debouncing. Querying PostgreSQL on every
keystroke for every user doesn't scale, even with the prefix index in
place (see `database.md`). A cache in front of PostgreSQL absorbs the
overwhelming majority of read traffic for popular prefixes, which is
exactly where the latency matters most for a typeahead UI.

## Pattern: cache-aside, not write-through

On a `/suggest` request:
1. Check the cache for the prefix.
2. **Hit** — return the cached suggestion list. No database query.
3. **Miss** — query PostgreSQL, return the result, and populate the
   cache for next time.

We do not update the cache on every write (write-through). Suggestion
lists only change when a query's count changes via `/search`, which
happens far less often than `/suggest` is read. Cache-aside means the
Postgres + serialization cost is only paid on a cache miss, not on every
search submission — write-through would mean recomputing and
re-caching a suggestion list on every single search, most of which
don't change any cached prefix's top-10 ordering.

## Why distribute the cache across multiple nodes at all

A single Redis instance is a single point of contention and a single
point of failure for the whole caching layer. Splitting the cache
across multiple nodes means:
- Read throughput scales roughly linearly with node count (each node
  serves a disjoint slice of the keyspace).
- One node going down only takes its slice of keys offline — the rest
  of the cache (and the system, via the Postgres fallback) keeps working.

This system runs 3 Redis nodes (`redis1`, `redis2`, `redis3`), each a
plain standalone Redis instance — no Redis Cluster mode, no gossip
protocol between them. Sharding is implemented at the application layer
instead, which is what consistent hashing is for.

## Why consistent hashing instead of `hash(key) % N`

The naive approach — `hash(prefix) % nodeCount` — works fine as long as
`nodeCount` never changes. The moment you add or remove a node,
`nodeCount` changes, and **almost every key remaps to a different
node**, because the modulus changes for nearly all keys at once. In
practice this means: scale from 3 nodes to 4, and ~75% of your cache
entries are suddenly "missing" from the node a request will check —
not because they were evicted, but because the routing function itself
moved them. The result is a full cache stampede to PostgreSQL exactly
when you're trying to scale up.

Consistent hashing solves this by mapping both **nodes** and **keys**
onto positions on a fixed numeric ring (we use the first 8 bytes of an
MD5 digest as a 64-bit position). A key is owned by the first node
position at or after its own position on the ring, walking clockwise.
When a node is added or removed, only the keys that fall between its
ring position and the *previous* node's position are affected — every
other key's owner is unchanged.

## Virtual nodes

Mapping each of the 3 physical nodes to a single ring position would
give a very uneven split — by chance, one node could end up owning 70%
of the ring's arc length, defeating the point of distributing load. To
fix this, each physical node is hashed under 150 distinct virtual node
identifiers (`"redis1#0"`, `"redis1#1"`, ... `"redis1#149"`), scattering
each physical node's ownership across many small, interspersed arcs.
This averages out to a roughly even split of keys across the 3 real
nodes without requiring more actual Redis instances.

## What `/cache/debug` proves

`GET /cache/debug?prefix=<prefix>` returns the node a prefix resolves to
and whether it's currently cached. This is the empirical evidence that
consistent hashing is actually doing its job:
- The same prefix always resolves to the same node across repeated
  calls (determinism — confirms the ring lookup isn't random).
- Different prefixes are distributed across all 3 nodes, not piling
  onto one (confirms the virtual-node spreading is working).

## TTL and invalidation

Cached suggestion lists carry a 10-minute TTL as a safety net — even if
invalidation logic has a bug or misses a case, no cached entry can be
stale for longer than 10 minutes.

The primary invalidation mechanism is explicit and immediate: when the
batch writer flushes a search submission for query `Q`, it invalidates
the cache entry for every prefix of `Q` (e.g. submitting "cars" 
invalidates "c", "ca", "car", "cars"). This keeps the cache consistent
with PostgreSQL within one flush cycle (≤5 seconds), rather than relying
on the full TTL window to eventually self-correct.

**Trade-off**: this means a burst of search submissions can temporarily
suppress the cache hit rate right after a flush, since the affected
prefixes are evicted and have to be repopulated from PostgreSQL on the
next read. This is the correct trade-off for correctness (no one sees
stale rankings) at a small, bounded cost to hit rate — see
`performance_report.md` for the phased load test that isolates and
measures this effect directly.

## Failure handling

Every cache read and write in `SuggestionService` is wrapped so that a
cache failure (node down, connection error, serialization error) falls
back to querying PostgreSQL directly rather than failing the request.
The cache is treated strictly as a latency optimization — never a
correctness dependency for `/suggest`.