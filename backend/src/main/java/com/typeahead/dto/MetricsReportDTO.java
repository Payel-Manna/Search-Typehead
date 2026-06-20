package com.typeahead.dto;

public class MetricsReportDTO {
    private long cacheHits;
    private long cacheMisses;
    private double cacheHitRate;
    private long dbReadCount;
    private long dbWriteCount;
    private long searchRequestsReceived; // requests absorbed into the buffer
    private long batchFlushCount;
    private double writeReductionRatio; // searchRequestsReceived / dbWriteCount

    private double suggestP50Ms;
    private double suggestP95Ms;
    private double suggestP99Ms;
    private double searchP50Ms;
    private double searchP95Ms;
    private double searchP99Ms;

    // Getters and setters

    public long getCacheHits() { return cacheHits; }
    public void setCacheHits(long cacheHits) { this.cacheHits = cacheHits; }

    public long getCacheMisses() { return cacheMisses; }
    public void setCacheMisses(long cacheMisses) { this.cacheMisses = cacheMisses; }

    public double getCacheHitRate() { return cacheHitRate; }
    public void setCacheHitRate(double cacheHitRate) { this.cacheHitRate = cacheHitRate; }

    public long getDbReadCount() { return dbReadCount; }
    public void setDbReadCount(long dbReadCount) { this.dbReadCount = dbReadCount; }

    public long getDbWriteCount() { return dbWriteCount; }
    public void setDbWriteCount(long dbWriteCount) { this.dbWriteCount = dbWriteCount; }

    public long getSearchRequestsReceived() { return searchRequestsReceived; }
    public void setSearchRequestsReceived(long searchRequestsReceived) { this.searchRequestsReceived = searchRequestsReceived; }

    public long getBatchFlushCount() { return batchFlushCount; }
    public void setBatchFlushCount(long batchFlushCount) { this.batchFlushCount = batchFlushCount; }

    public double getWriteReductionRatio() { return writeReductionRatio; }
    public void setWriteReductionRatio(double writeReductionRatio) { this.writeReductionRatio = writeReductionRatio; }

    public double getSuggestP50Ms() { return suggestP50Ms; }
    public void setSuggestP50Ms(double suggestP50Ms) { this.suggestP50Ms = suggestP50Ms; }

    public double getSuggestP95Ms() { return suggestP95Ms; }
    public void setSuggestP95Ms(double suggestP95Ms) { this.suggestP95Ms = suggestP95Ms; }

    public double getSuggestP99Ms() { return suggestP99Ms; }
    public void setSuggestP99Ms(double suggestP99Ms) { this.suggestP99Ms = suggestP99Ms; }

    public double getSearchP50Ms() { return searchP50Ms; }
    public void setSearchP50Ms(double searchP50Ms) { this.searchP50Ms = searchP50Ms; }

    public double getSearchP95Ms() { return searchP95Ms; }
    public void setSearchP95Ms(double searchP95Ms) { this.searchP95Ms = searchP95Ms; }

    public double getSearchP99Ms() { return searchP99Ms; }
    public void setSearchP99Ms(double searchP99Ms) { this.searchP99Ms = searchP99Ms; }
}