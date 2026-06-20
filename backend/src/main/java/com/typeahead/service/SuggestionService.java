package com.typeahead.service;

import com.typeahead.cache.CacheRouterService;
import com.typeahead.dto.SuggestionDTO;
import com.typeahead.metrics.MetricsRegistry;
import com.typeahead.entity.SearchQuery;
import com.typeahead.repository.SearchQueryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class SuggestionService {

    private static final Logger log = LoggerFactory.getLogger(SuggestionService.class);

    private final SearchQueryRepository repository;
    private final CacheRouterService cacheRouter;
    private final JsonMapper jsonMapper;
    private final MetricsRegistry metrics;
    private static final int SUGGESTION_LIMIT = 10;

    @Autowired
    public SuggestionService(SearchQueryRepository repository,
                              CacheRouterService cacheRouter,
                              JsonMapper jsonMapper,
                              MetricsRegistry metrics) {
        this.repository = repository;
        this.cacheRouter = cacheRouter;
        this.jsonMapper = jsonMapper;
        this.metrics = metrics;
    }

    /**
     * Cache-aside read pattern:
     *   1. Check the Redis node owning this prefix (via consistent hashing).
     *   2. On hit, deserialize and return -- no Postgres roundtrip.
     *   3. On miss, query Postgres, then populate the cache for next time.
     *
     * Wrapped in latency timing for the performance report (section 10):
     * we measure wall-clock time for the WHOLE method, so the recorded
     * latency reflects exactly what a real client of /suggest would see,
     * including cache lookup + (on miss) DB query + serialization.
     */
    public List<SuggestionDTO> getSuggestions(String prefix) {
        long startNanos = System.nanoTime();
        try {
            return getSuggestionsInternal(prefix);
        } finally {
            long elapsedMicros = (System.nanoTime() - startNanos) / 1000;
            metrics.recordSuggestLatency(elapsedMicros);
        }
    }

    private List<SuggestionDTO> getSuggestionsInternal(String prefix) {
        String normalized = prefix.trim().toLowerCase();
        if (normalized.isEmpty()) {
            return List.of();
        }

        try {
            String cached = cacheRouter.get(normalized);
            if (cached != null) {
                metrics.recordCacheHit();
                return jsonMapper.readValue(cached, new TypeReference<List<SuggestionDTO>>() {});
            }
            metrics.recordCacheMiss();
        } catch (Exception e) {
            // Cache failures should never break the suggest API -- fall through
            // to Postgres. Counted as a miss since we did fall through to the DB.
            metrics.recordCacheMiss();
            log.warn("Cache read failed for prefix '{}', falling back to DB", normalized, e);
        }

        metrics.recordDbRead();
        List<SearchQuery> results = repository.findTopByPrefix(normalized, SUGGESTION_LIMIT);
        List<SuggestionDTO> suggestions = results.stream()
                .map(sq -> new SuggestionDTO(sq.getQuery(), sq.getTotalCount()))
                .collect(Collectors.toList());

        try {
            cacheRouter.put(normalized, jsonMapper.writeValueAsString(suggestions));
        } catch (Exception e) {
            log.warn("Cache write failed for prefix '{}'", normalized, e);
        }

        return suggestions;
    }
}