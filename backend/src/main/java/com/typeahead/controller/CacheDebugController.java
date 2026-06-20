package com.typeahead.controller;

import com.typeahead.cache.CacheRouterService;
import com.typeahead.dto.CacheDebugDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/cache")
public class CacheDebugController {

    private final CacheRouterService cacheRouter;

    @Autowired
    public CacheDebugController(CacheRouterService cacheRouter) {
        this.cacheRouter = cacheRouter;
    }

    /**
     * Shows which physical Redis node a prefix is routed to, and whether
     * it's currently cached. Useful for demonstrating consistent hashing
     * is actually working (e.g. show that "car" and "care" might land on
     * different nodes, and that the assignment is stable across requests).
     */
    @GetMapping("/debug")
    public CacheDebugDTO debug(@RequestParam("prefix") String prefix) {
        String normalized = prefix.trim().toLowerCase();
        String node = cacheRouter.resolveNodeFor(normalized);
        String cached = cacheRouter.get(normalized);
        return new CacheDebugDTO(normalized, node, cached != null, cached);
    }
}
