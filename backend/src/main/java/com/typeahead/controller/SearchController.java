package com.typeahead.controller;

import com.typeahead.batch.SearchCountBuffer;
import com.typeahead.dto.SearchRequestDTO;
import com.typeahead.dto.SearchResponseDTO;
import com.typeahead.metrics.MetricsRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@CrossOrigin(origins = "*")
public class SearchController {

    private final SearchCountBuffer buffer;
    private final MetricsRegistry metrics;

    @Autowired
    public SearchController(SearchCountBuffer buffer, MetricsRegistry metrics) {
        this.buffer = buffer;
        this.metrics = metrics;
    }

    @PostMapping("/search")
    public ResponseEntity<SearchResponseDTO> recordSearch(@RequestBody SearchRequestDTO request) {
        long startNanos = System.nanoTime();
        try {
            if (request.getQuery() == null || request.getQuery().isBlank()) {
                return ResponseEntity.badRequest().body(new SearchResponseDTO("Query is required"));
            }
            String normalized = request.getQuery().trim().toLowerCase();
            buffer.increment(normalized);
            // Every accepted request counts toward the "writes we would have
            // done without batching" baseline -- this is the numerator's
            // opposite number for the write-reduction ratio computed in the
            // performance report: requests_received / actual_db_writes.
            metrics.recordBufferedIncrement();
            return ResponseEntity.ok(new SearchResponseDTO("Searched"));
        } finally {
            metrics.recordSearchLatency((System.nanoTime() - startNanos) / 1000);
        }
    }
}