package com.typeahead.cache;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Single entry point for cache reads/writes. Hides the consistent-hashing
 * routing decision from callers -- SuggestionService just calls get/put,
 * this class decides which physical Redis node to talk to.
 */
@Service
public class CacheRouterService {

    private final Map<String, RedisTemplate<String, String>> nodeTemplates;
    private ConsistentHashRing ring;

    private static final Duration TTL = Duration.ofMinutes(10);

    @Autowired
    public CacheRouterService(Map<String, RedisTemplate<String, String>> redisNodeTemplates) {
        this.nodeTemplates = redisNodeTemplates;
    }

    @PostConstruct
    public void initRing() {
        this.ring = new ConsistentHashRing(List.copyOf(nodeTemplates.keySet()));
    }

    /** Cache key is the normalized prefix; value is a JSON-serialized suggestion list. */
    public String get(String prefix) {
        String node = ring.getNode(prefix);
        return nodeTemplates.get(node).opsForValue().get(cacheKey(prefix));
    }

    public void put(String prefix, String serializedSuggestions) {
        String node = ring.getNode(prefix);
        nodeTemplates.get(node).opsForValue().set(cacheKey(prefix), serializedSuggestions, TTL);
    }

    /**
     * Invalidate a cached prefix entry. Called when a search updates counts
     * for queries that share this prefix's cache entry, so stale rankings
     * don't linger for the full TTL.
     */
    public void invalidate(String prefix) {
        String node = ring.getNode(prefix);
        nodeTemplates.get(node).delete(cacheKey(prefix));
    }

    public String resolveNodeFor(String prefix) {
        return ring.getNode(prefix);
    }

    public ConsistentHashRing getRing() {
        return ring;
    }

    private String cacheKey(String prefix) {
        return "suggest:" + prefix;
    }
}