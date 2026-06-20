package com.typeahead.dto;

public class CacheDebugDTO {
    private String prefix;
    private String assignedNode;
    private boolean cacheHit;
    private String cachedValue; // null if miss

    public CacheDebugDTO() {}

    public CacheDebugDTO(String prefix, String assignedNode, boolean cacheHit, String cachedValue) {
        this.prefix = prefix;
        this.assignedNode = assignedNode;
        this.cacheHit = cacheHit;
        this.cachedValue = cachedValue;
    }

    public String getPrefix() { return prefix; }
    public void setPrefix(String prefix) { this.prefix = prefix; }

    public String getAssignedNode() { return assignedNode; }
    public void setAssignedNode(String assignedNode) { this.assignedNode = assignedNode; }

    public boolean isCacheHit() { return cacheHit; }
    public void setCacheHit(boolean cacheHit) { this.cacheHit = cacheHit; }

    public String getCachedValue() { return cachedValue; }
    public void setCachedValue(String cachedValue) { this.cachedValue = cachedValue; }
}