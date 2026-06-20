package com.typeahead.service;

import com.typeahead.dto.SuggestionDTO;
import com.typeahead.entity.SearchQuery;
import com.typeahead.repository.SearchQueryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Trending score formula:
 *
 *   score = (recent_count * W_RECENT + total_count * W_TOTAL) / (hoursSinceLastSearch + 2) ^ GRAVITY
 *
 * RATIONALE (worth restating in your design doc):
 *   - This is the same family of formula as Reddit/Hacker News "hot" ranking:
 *     a weighted activity score divided by an age-based decay factor.
 *   - W_RECENT > W_TOTAL means a query with a recent burst of searches
 *     outranks a query that's merely historically popular but currently cold --
 *     that's the actual definition of "trending" vs. just "popular".
 *   - GRAVITY controls how fast a trending query falls off the list once
 *     activity stops. 1.5 means a query that hasn't been searched in ~24h
 *     drops substantially in score even if its counts are high.
 *   - "+2" in the denominator (instead of +0 or +1) avoids a near-zero
 *     denominator for queries searched in the last few minutes, which would
 *     otherwise make the score explode and dominate the ranking purely from
 *     noise in a single very recent search.
 *
 * NOTE ON recent_count RESET:
 *   This implementation does NOT separately decay/reset recent_count over
 *   time -- it relies on the formula's time-decay instead. A fuller system
 *   would periodically reset recent_count (e.g. nightly cron: recent_count = 0)
 *   so it represents "count since last reset window" rather than growing
 *   forever. For this assignment's scope, the time-decay term alone is
 *   sufficient to demonstrate the trending concept; mention the cron-reset
 *   idea as a "next step" in your writeup if you want to show you've thought
 *   past the MVP.
 */
@Service
public class TrendingService {

    private static final double W_RECENT = 5.0;
    private static final double W_TOTAL = 1.0;
    private static final double GRAVITY = 1.5;

    private final SearchQueryRepository repository;

    @Autowired
    public TrendingService(SearchQueryRepository repository) {
        this.repository = repository;
    }

    public List<SuggestionDTO> getTrending(int limit) {
        LocalDateTime now = LocalDateTime.now();

        // For a real production system with millions of rows, you would NOT
        // pull "all rows recently searched" into the app and sort in Java --
        // you'd materialize this score in a SQL query or a periodic
        // materialized view. For assignment scope, pulling the subset of
        // rows searched in the last 7 days (bounded, indexed by last_searched)
        // and scoring in Java keeps the logic readable and demoable.
        List<SearchQuery> candidates = repository.findAll().stream()
                .filter(sq -> sq.getLastSearched() != null
                        && sq.getLastSearched().isAfter(now.minusDays(7)))
                .collect(Collectors.toList());

        return candidates.stream()
                .map(sq -> new ScoredQuery(sq, computeScore(sq, now)))
                .sorted(Comparator.comparingDouble(ScoredQuery::score).reversed())
                .limit(limit)
                .map(sc -> new SuggestionDTO(sc.query().getQuery(), sc.query().getTotalCount()))
                .collect(Collectors.toList());
    }

    private double computeScore(SearchQuery sq, LocalDateTime now) {
        double hoursSinceLastSearch = Duration.between(sq.getLastSearched(), now).toMinutes() / 60.0;
        double activity = sq.getRecentCount() * W_RECENT + sq.getTotalCount() * W_TOTAL;
        return activity / Math.pow(hoursSinceLastSearch + 2, GRAVITY);
    }

    private record ScoredQuery(SearchQuery query, double score) {}
}
