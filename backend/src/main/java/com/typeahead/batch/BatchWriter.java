package com.typeahead.batch;

import com.typeahead.cache.CacheRouterService;
import com.typeahead.metrics.MetricsRegistry;
import com.typeahead.entity.SearchQuery;
import com.typeahead.repository.SearchQueryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;

@Component
public class BatchWriter {

    private static final Logger log = LoggerFactory.getLogger(BatchWriter.class);

    private final SearchCountBuffer buffer;
    private final SearchQueryRepository repository;
    private final CacheRouterService cacheRouter;
    private final MetricsRegistry metrics;

    @Autowired
    public BatchWriter(SearchCountBuffer buffer,
                        SearchQueryRepository repository,
                        CacheRouterService cacheRouter,
                        MetricsRegistry metrics) {
        this.buffer = buffer;
        this.repository = repository;
        this.cacheRouter = cacheRouter;
        this.metrics = metrics;
    }

    @Scheduled(fixedRate = 5000) // every 5 seconds
    @Transactional
    public void flush() {
        Map<String, Long> pending = buffer.drain();
        if (pending.isEmpty()) {
            return;
        }

        metrics.recordBatchFlush();

        LocalDateTime now = LocalDateTime.now();
        int updated = 0;
        int inserted = 0;

        for (Map.Entry<String, Long> entry : pending.entrySet()) {
            String query = entry.getKey();
            long increment = entry.getValue();

            // WRITE-REDUCTION EVIDENCE (section 8): each entry here represents
            // one DB write, regardless of how many individual /search requests
            // (increment of `increment`) were absorbed into it. If 500 users
            // searched "iphone" in this 5s window, that's 500 buffered
            // increments collapsed into exactly 1 DB write here. Compare
            // metrics.getBatchedWriteCount() (total /search requests received)
            // against metrics.getDbWriteCount() (actual rows written) to show
            // the reduction ratio in your performance report.
            metrics.recordDbWrite();

            int rowsAffected = repository.incrementCount(query, increment, now);
            if (rowsAffected == 0) {
                SearchQuery newQuery = new SearchQuery(query);
                newQuery.setTotalCount(increment);
                newQuery.setRecentCount(increment);
                newQuery.setLastSearched(now);
                repository.save(newQuery);
                inserted++;
            } else {
                updated++;
            }

            invalidateAffectedPrefixes(query);
        }

        log.info("Batch flush: {} queries updated, {} inserted ({} total, {} requests absorbed)",
                updated, inserted, pending.size(), pending.values().stream().mapToLong(Long::longValue).sum());
    }

    private void invalidateAffectedPrefixes(String query) {
        for (int len = 1; len <= query.length(); len++) {
            cacheRouter.invalidate(query.substring(0, len));
        }
    }
}