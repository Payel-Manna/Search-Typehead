"""
Load test for the Search Typeahead backend.

Run this AFTER the Spring Boot app is up and the dataset is ingested.

Usage:
    pip install requests --break-system-packages
    python3 load_test.py

DESIGN: four phases instead of one combined run.

WHY: a single interleaved load test gives you one hit-rate number that
conflates two separate effects -- cache warmth and invalidation churn --
and you can't decompose it afterward. Section 7 of the assignment explicitly
asks you to explain "how the cache is updated or invalidated when rankings
change," and section 10 asks for hit-rate evidence. Phasing the test isolates
each effect so you have a clean causal story for both:

  Phase 1 (warmup, read-only):
      /suggest-only traffic against popular prefixes. Hit rate should climb
      from 0% toward a steady ceiling as the cache fills. Proves cache-aside
      works.

  Phase 2 (write pressure):
      /search submissions for known queries. Shows the batch writer
      collapsing N requests into far fewer DB writes (section 8 evidence).

  Phase 3 (post-write reads / invalidation evidence):
      Immediately resume /suggest-only traffic on the SAME prefixes that
      were just searched in Phase 2. Hit rate should visibly DIP right
      after Phase 2's flush, because BatchWriter invalidated those
      prefixes' cache entries -- then climb back up as the cache refills.
      This is direct, demonstrable evidence of invalidation behavior.

  Phase 4 (combined/sustained):
      Interleaved /suggest + /search traffic, run together. This is the
      "realistic production-like" number -- report it separately and
      labeled distinctly from the isolated phases above. You want both:
      phased numbers for explaining mechanism, combined number for
      claiming realistic throughput.

Each phase resets metrics first, so the four reports are independent and
comparable -- you're not accumulating noise from one phase into the next.
"""

import requests
import random
import string
import time
import json

BASE_URL = "http://localhost:8080"

POPULAR_PREFIX_REQUESTS = 1500
LONG_TAIL_PREFIX_REQUESTS = 300
SEARCH_SUBMISSIONS = 800
COMBINED_DURATION_REQUESTS = 1500  # total requests in the combined phase

# Based on this project's actual ingested AOL dataset top queries
# (confirmed via: SELECT query, total_count FROM search_queries
#  ORDER BY total_count DESC LIMIT 10;) -- adjust if your data differs.
POPULAR_PREFIXES = ["google", "yahoo", "ebay", "mapquest", "myspace", "car", "free", "yellow"]
SEARCH_QUERIES = ["car insurance", "yahoo mail", "google maps", "ebay motors"]
# Prefixes of the SEARCH_QUERIES above, used in Phase 3 to specifically probe
# the prefixes we know just got invalidated by Phase 2's writes.
INVALIDATION_PROBE_PREFIXES = ["car", "yahoo", "google", "ebay"]


def random_long_tail_prefix():
    length = random.randint(2, 4)
    return "".join(random.choices(string.ascii_lowercase, k=length))


def reset_metrics():
    requests.post(f"{BASE_URL}/metrics/reset").raise_for_status()


def get_report():
    return requests.get(f"{BASE_URL}/metrics/report").json()


def print_report(label, report):
    print(f"--- {label} ---")
    print(f"  Cache hit rate:          {report['cacheHitRate'] * 100:.1f}% "
          f"({report['cacheHits']} hits / {report['cacheMisses']} misses)")
    print(f"  DB reads:                {report['dbReadCount']}")
    print(f"  DB writes:               {report['dbWriteCount']}")
    print(f"  Search requests received:{report['searchRequestsReceived']}")
    print(f"  Write reduction ratio:   {report['writeReductionRatio']:.1f}x")
    print(f"  /suggest p50/p95/p99 ms: "
          f"{report['suggestP50Ms']:.2f} / {report['suggestP95Ms']:.2f} / {report['suggestP99Ms']:.2f}")
    if report['searchRequestsReceived'] > 0:
        print(f"  /search  p50/p95/p99 ms: "
              f"{report['searchP50Ms']:.2f} / {report['searchP95Ms']:.2f} / {report['searchP99Ms']:.2f}")
    print()
    return report


def phase1_warmup():
    print("PHASE 1: Cache warmup (read-only)")
    reset_metrics()
    for _ in range(POPULAR_PREFIX_REQUESTS):
        requests.get(f"{BASE_URL}/suggest", params={"q": random.choice(POPULAR_PREFIXES)})
    for _ in range(LONG_TAIL_PREFIX_REQUESTS):
        requests.get(f"{BASE_URL}/suggest", params={"q": random_long_tail_prefix()})
    return print_report("Phase 1: Warmup", get_report())


def phase2_write_pressure():
    print("PHASE 2: Write pressure (search submissions)")
    reset_metrics()
    for _ in range(SEARCH_SUBMISSIONS):
        requests.post(f"{BASE_URL}/search", json={"query": random.choice(SEARCH_QUERIES)})
    print("  Waiting 6s for batch writer to flush (interval is 5s)...")
    time.sleep(6)
    return print_report("Phase 2: Write pressure", get_report())


def phase3_invalidation_evidence():
    print("PHASE 3: Post-write reads (invalidation evidence)")
    reset_metrics()
    # First wave: exactly ONE request per probed prefix. This is deliberately
    # small -- a large batch here would let the cache repopulate mid-wave
    # (request 2 onward would hit what request 1 just cached), diluting the
    # "immediately after invalidation" signal into a mixed average. One
    # request per prefix is the only way to genuinely catch the cold moment
    # right after BatchWriter's invalidation, before anything refills it.
    for prefix in INVALIDATION_PROBE_PREFIXES:
        requests.get(f"{BASE_URL}/suggest", params={"q": prefix})
    immediate_report = get_report()
    immediate_hit_rate = immediate_report['cacheHitRate']

    # Second wave: same prefixes, many repeats -- the first request per
    # prefix here still misses (nothing cached it between waves), but
    # everything after is a hit, so this wave's aggregate hit rate should
    # recover toward Phase 1's steady-state level.
    reset_metrics()
    for _ in range(800):
        requests.get(f"{BASE_URL}/suggest", params={"q": random.choice(INVALIDATION_PROBE_PREFIXES)})
    recovery_report = get_report()

    print(f"  Immediately after invalidation: {immediate_hit_rate * 100:.1f}% hit rate (expect LOW)")
    print(f"  After cache refill:              {recovery_report['cacheHitRate'] * 100:.1f}% hit rate (expect HIGH, similar to Phase 1)")
    print()
    return {"immediate": immediate_report, "recovery": recovery_report}


def phase4_combined():
    print("PHASE 4: Combined sustained load (realistic interleaved traffic)")
    reset_metrics()
    for _ in range(COMBINED_DURATION_REQUESTS):
        # ~80% reads, ~20% writes -- a rough, defensible approximation of
        # typeahead traffic shape (every keystroke is a read; only a fraction
        # of sessions end in a submitted search).
        if random.random() < 0.8:
            prefix = random.choice(POPULAR_PREFIXES) if random.random() < 0.7 else random_long_tail_prefix()
            requests.get(f"{BASE_URL}/suggest", params={"q": prefix})
        else:
            requests.post(f"{BASE_URL}/search", json={"query": random.choice(SEARCH_QUERIES)})
    time.sleep(6)  # let any trailing batch flush land before reading the report
    return print_report("Phase 4: Combined sustained load", get_report())


def show_consistent_hashing_evidence():
    print("CONSISTENT HASHING EVIDENCE (same prefix -> same node, stable across calls)")
    test_prefixes = ["car", "care", "carpet", "house", "weather", "abc", "xyz"]
    for prefix in test_prefixes:
        data = requests.get(f"{BASE_URL}/cache/debug", params={"prefix": prefix}).json()
        print(f"  {prefix!r:12} -> {data['assignedNode']:8} (cacheHit={data['cacheHit']})")
    print()


if __name__ == "__main__":
    print("=" * 70)
    print("SEARCH TYPEAHEAD -- PHASED PERFORMANCE TEST")
    print("=" * 70)
    print()

    all_results = {}
    all_results["phase1_warmup"] = phase1_warmup()
    all_results["phase2_write_pressure"] = phase2_write_pressure()
    all_results["phase3_invalidation"] = phase3_invalidation_evidence()
    all_results["phase4_combined"] = phase4_combined()
    show_consistent_hashing_evidence()

    with open("performance_report.json", "w") as f:
        json.dump(all_results, f, indent=2)
    print("Full phased report saved to performance_report.json")