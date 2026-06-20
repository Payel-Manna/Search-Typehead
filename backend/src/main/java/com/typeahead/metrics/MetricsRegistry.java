package com.typeahead.metrics;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory counters and latency samples for the performance report.
 *
 * WHY HAND-ROLLED INSTEAD OF MICROMETER/ACTUATOR METRICS:
 *   You already have spring-boot-starter-actuator on the classpath, which
 *   gives you /actuator/metrics for free with Micrometer underneath -- that
 *   is the "real" production answer and worth mentioning in your design doc
 *   as the path you'd take at scale. For THIS assignment, a small dedicated
 *   class is more transparent: you can point directly at this file in your
 *   viva and explain exactly what's being counted and why, rather than
 *   pointing at a framework's internals you didn't write. Transparency over
 *   sophistication, given section 11's emphasis on being able to explain
 *   every line.
 *
 * WHY LongAdder for counters, CopyOnWriteArrayList for latency samples:
 *   Same reasoning as SearchCountBuffer -- low contention overhead under
 *   concurrent requests. CopyOnWriteArrayList is fine here ONLY because we
 *   read it rarely (once, at report-generation time) and the sample count
 *   for a load test is bounded (thousands, not millions) -- don't reuse this
 *   pattern for high-frequency writes elsewhere.
 */
@Component
public class MetricsRegistry {

    private final LongAdder cacheHits = new LongAdder();
    private final LongAdder cacheMisses = new LongAdder();
    private final LongAdder dbReadCount = new LongAdder();
    private final LongAdder dbWriteCount = new LongAdder();
    private final LongAdder batchedWriteCount = new LongAdder(); // individual increments absorbed into batches
    private final LongAdder batchFlushCount = new LongAdder();   // actual flush() invocations that hit the DB

    private final CopyOnWriteArrayList<Long> suggestLatenciesMicros = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Long> searchLatenciesMicros = new CopyOnWriteArrayList<>();

    public void recordCacheHit() { cacheHits.increment(); }
    public void recordCacheMiss() { cacheMisses.increment(); }
    public void recordDbRead() { dbReadCount.increment(); }
    public void recordDbWrite() { dbWriteCount.increment(); }
    public void recordBufferedIncrement() { batchedWriteCount.increment(); }
    public void recordBatchFlush() { batchFlushCount.increment(); }

    public void recordSuggestLatency(long micros) { suggestLatenciesMicros.add(micros); }
    public void recordSearchLatency(long micros) { searchLatenciesMicros.add(micros); }

    public long getCacheHits() { return cacheHits.sum(); }
    public long getCacheMisses() { return cacheMisses.sum(); }
    public long getDbReadCount() { return dbReadCount.sum(); }
    public long getDbWriteCount() { return dbWriteCount.sum(); }
    public long getBatchedWriteCount() { return batchedWriteCount.sum(); }
    public long getBatchFlushCount() { return batchFlushCount.sum(); }

    public double getCacheHitRate() {
        long total = getCacheHits() + getCacheMisses();
        return total == 0 ? 0.0 : (double) getCacheHits() / total;
    }

    public java.util.List<Long> getSuggestLatencies() { return new java.util.ArrayList<>(suggestLatenciesMicros); }
    public java.util.List<Long> getSearchLatencies() { return new java.util.ArrayList<>(searchLatenciesMicros); }

    public void reset() {
        cacheHits.reset();
        cacheMisses.reset();
        dbReadCount.reset();
        dbWriteCount.reset();
        batchedWriteCount.reset();
        batchFlushCount.reset();
        suggestLatenciesMicros.clear();
        searchLatenciesMicros.clear();
    }
}