package com.typeahead.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "search_queries")
@NoArgsConstructor   // required by JPA -- entities must have a no-arg constructor
@AllArgsConstructor  // gives @Builder a constructor covering every field to build from
@Builder
public class SearchQuery {

    @Id
    @Column(name = "query", length = 255)
    private String query;

    @Column(name = "total_count", nullable = false)
    private Long totalCount;

    @Column(name = "recent_count", nullable = false)
    private Long recentCount;

    @Column(name = "last_searched")
    private LocalDateTime lastSearched;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    // Convenience constructor for the common "just give me a query string"
    // case (e.g. BatchWriter creating a brand-new row). Lombok's
    // @AllArgsConstructor covers the full-field constructor; this one is
    // hand-written on top of it since Lombok can't generate two constructors
    // with different arities automatically.
    public SearchQuery(String query) {
        this.query = query;
        this.totalCount = 0L;
        this.recentCount = 0L;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    // Getters and setters
    // NOTE: kept explicit (not @Getter/@Setter) since that's what your
    // codebase already had and other files may already depend on these
    // exact method signatures. If you'd rather Lombok-generate these too,
    // swap to @Getter @Setter on the class and delete the methods below.

    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }

    public Long getTotalCount() { return totalCount; }
    public void setTotalCount(Long totalCount) { this.totalCount = totalCount; }

    public Long getRecentCount() { return recentCount; }
    public void setRecentCount(Long recentCount) { this.recentCount = recentCount; }

    public LocalDateTime getLastSearched() { return lastSearched; }
    public void setLastSearched(LocalDateTime lastSearched) { this.lastSearched = lastSearched; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}