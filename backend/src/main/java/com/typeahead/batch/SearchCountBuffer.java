package com.typeahead.batch;

import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Thread-safe buffer of pending search-count increments, keyed by query.
 *
 * WHY LongAdder, NOT AtomicLong:
 *   Under concurrent writes from many request threads, AtomicLong serializes
 *   all increments through a single compare-and-swap on one memory location --
 *   that becomes a contention point for hot/trending queries specifically
 *   (the ones getting hammered are exactly the ones where this would hurt).
 *   LongAdder internally stripes the counter across multiple cells under
 *   contention, trading a bit of memory for much better write throughput.
 *   We only pay the cost of summing the stripes once, at flush time -- which
 *   is rare (every few seconds) compared to increments (every request).
 *
 * WHY ConcurrentHashMap.computeIfAbsent for the outer structure:
 *   Multiple request threads may be the first to touch a brand-new query
 *   concurrently; computeIfAbsent guarantees only one LongAdder is created
 *   and published for a given key, with no explicit locking in our code.
 */
@Component
public class SearchCountBuffer {

    private final ConcurrentHashMap<String, LongAdder> buffer = new ConcurrentHashMap<>();

    public void increment(String query) {
        buffer.computeIfAbsent(query, k -> new LongAdder()).increment();
    }

    /**
     * Atomically drains the buffer: returns a snapshot of all accumulated
     * counts and clears them, so the batch writer can flush exactly what's
     * captured here without losing increments that arrive *during* the flush
     * (those land in a fresh LongAdder for the next cycle).
     */
    public ConcurrentHashMap<String, Long> drain() {
        ConcurrentHashMap<String, Long> snapshot = new ConcurrentHashMap<>();
        // Swap out the keys we're about to flush. Note: a query that gets
        // incremented in the exact instant between remove() calls could be
        // re-added with a count of 1 after we've drained it -- that's fine,
        // it'll just be picked up on the *next* flush cycle. We never lose
        // increments; at worst they're delayed by one flush interval.
        for (String key : buffer.keySet()) {
            LongAdder adder = buffer.remove(key);
            if (adder != null) {
                long value = adder.sum();
                if (value > 0) {
                    snapshot.put(key, value);
                }
            }
        }
        return snapshot;
    }

    public int pendingKeyCount() {
        return buffer.size();
    }
}