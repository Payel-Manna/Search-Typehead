package com.typeahead.controller;

import com.typeahead.dto.MetricsReportDTO;
import com.typeahead.metrics.MetricsRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.List;

@RestController
@RequestMapping("/metrics")
public class MetricsController {

    private final MetricsRegistry metrics;

    @Autowired
    public MetricsController(MetricsRegistry metrics) {
        this.metrics = metrics;
    }

    /**
     * Returns the full performance report: cache hit rate, DB read/write
     * counts, write-reduction ratio, and latency percentiles for /suggest
     * and /search. Intended to be hit once at the END of a load-test run
     * (see load_test.py) -- the numbers accumulate from whenever the app
     * started or was last reset via POST /metrics/reset.
     */
    @GetMapping("/report")
    public MetricsReportDTO report() {
        MetricsReportDTO dto = new MetricsReportDTO();

        dto.setCacheHits(metrics.getCacheHits());
        dto.setCacheMisses(metrics.getCacheMisses());
        dto.setCacheHitRate(metrics.getCacheHitRate());
        dto.setDbReadCount(metrics.getDbReadCount());
        dto.setDbWriteCount(metrics.getDbWriteCount());
        dto.setSearchRequestsReceived(metrics.getBatchedWriteCount());
        dto.setBatchFlushCount(metrics.getBatchFlushCount());

        long writes = metrics.getDbWriteCount();
        dto.setWriteReductionRatio(writes == 0 ? 0.0 : (double) metrics.getBatchedWriteCount() / writes);

        List<Long> suggestLatencies = metrics.getSuggestLatencies();
        double[] suggestPercentiles = percentiles(suggestLatencies, 50, 95, 99);
        dto.setSuggestP50Ms(suggestPercentiles[0]);
        dto.setSuggestP95Ms(suggestPercentiles[1]);
        dto.setSuggestP99Ms(suggestPercentiles[2]);

        List<Long> searchLatencies = metrics.getSearchLatencies();
        double[] searchPercentiles = percentiles(searchLatencies, 50, 95, 99);
        dto.setSearchP50Ms(searchPercentiles[0]);
        dto.setSearchP95Ms(searchPercentiles[1]);
        dto.setSearchP99Ms(searchPercentiles[2]);

        return dto;
    }

    @PostMapping("/reset")
    public void reset() {
        metrics.reset();
    }

    /**
     * Computes percentiles from raw microsecond samples, converting to ms.
     * Sorts a COPY of the list (not the original) -- O(n log n) per call,
     * which is fine since this is only invoked once per report request,
     * not per individual /suggest or /search call.
     */
    private double[] percentiles(List<Long> samplesMicros, int... percentileTargets) {
        if (samplesMicros.isEmpty()) {
            return new double[percentileTargets.length]; // all zeros
        }
        List<Long> sorted = new java.util.ArrayList<>(samplesMicros);
        Collections.sort(sorted);

        double[] results = new double[percentileTargets.length];
        for (int i = 0; i < percentileTargets.length; i++) {
            int index = (int) Math.ceil(percentileTargets[i] / 100.0 * sorted.size()) - 1;
            index = Math.max(0, Math.min(index, sorted.size() - 1));
            results[i] = sorted.get(index) / 1000.0; // micros -> ms
        }
        return results;
    }
}