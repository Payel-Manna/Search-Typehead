package com.typeahead.cache;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Consistent hash ring for distributing cache keys across N Redis nodes.
 *
 * WHY VIRTUAL NODES (a.k.a. replicas):
 *   With only 3 physical nodes mapped directly onto the ring, the hash space
 *   between them is uneven -- one node could end up owning 70% of the ring by
 *   chance, defeating the point of "distribution". By hashing each physical
 *   node under many virtual node IDs (e.g. "redis1#0", "redis1#1", ... "redis1#149"),
 *   we scatter each physical node's ownership across many small arcs of the
 *   ring, which averages out to a roughly even split of keys.
 *
 * WHY THIS MATTERS FOR THE ASSIGNMENT'S REQUIREMENT ("cache distribution
 *   should use consistent hashing"):
 *   The property being demonstrated is: if you remove or add a Redis node,
 *   only the keys whose ring-position falls in that node's arc move --
 *   everything else stays put. With naive `hash(key) % nodeCount`, changing
 *   nodeCount remaps nearly every key, causing a full cache stampede to
 *   Postgres. This class is what the /cache/debug endpoint inspects to prove
 *   that property.
 */
public class ConsistentHashRing {

    private static final int VIRTUAL_NODES_PER_PHYSICAL = 150;

    // Ring position (hash) -> physical node identifier (e.g. "redis1")
    private final SortedMap<Long, String> ring = new TreeMap<>();

    public ConsistentHashRing(List<String> physicalNodes) {
        for (String node : physicalNodes) {
            addNode(node);
        }
    }

    public void addNode(String node) {
        for (int i = 0; i < VIRTUAL_NODES_PER_PHYSICAL; i++) {
            long hash = hash(node + "#" + i);
            ring.put(hash, node);
        }
    }

    public void removeNode(String node) {
        for (int i = 0; i < VIRTUAL_NODES_PER_PHYSICAL; i++) {
            long hash = hash(node + "#" + i);
            ring.remove(hash);
        }
    }

    /**
     * Returns which physical node owns this key: walk clockwise from the
     * key's hash position to the first virtual node >= that position.
     * Wraps around to the smallest key if we're past the last entry (ring topology).
     */
    public String getNode(String key) {
        if (ring.isEmpty()) {
            throw new IllegalStateException("No nodes in the hash ring");
        }
        long hash = hash(key);
        SortedMap<Long, String> tailMap = ring.tailMap(hash);
        Long nodeHash = tailMap.isEmpty() ? ring.firstKey() : tailMap.firstKey();
        return ring.get(nodeHash);
    }

    /** Exposes the full ring assignment for the /cache/debug endpoint. */
    public SortedMap<Long, String> getRingSnapshot() {
        return new TreeMap<>(ring);
    }

    private long hash(String input) {
        try {
            MessageDigest md5 = MessageDigest.getInstance("MD5");
            byte[] digest = md5.digest(input.getBytes());
            // Use the first 8 bytes of the MD5 digest as a 64-bit hash.
            // MD5 (not for security here, just for good uniform distribution)
            // is the conventional choice for consistent hashing rings.
            long hash = 0;
            for (int i = 0; i < 8; i++) {
                hash = (hash << 8) | (digest[i] & 0xFF);
            }
            return hash;
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("MD5 not available", e);
        }
    }
}