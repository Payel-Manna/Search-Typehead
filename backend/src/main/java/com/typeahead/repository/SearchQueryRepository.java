package com.typeahead.repository;

import com.typeahead.entity.SearchQuery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface SearchQueryRepository extends JpaRepository<SearchQuery, String> {

    /**
     * Top-N suggestions for a prefix, ordered by total_count.
     * native query so we control the LIKE pattern and LIMIT precisely,
     * and so the prefix index (text_pattern_ops) is actually used.
     */
    @Query(value = """
        SELECT * FROM search_queries
        WHERE query LIKE :prefix || '%'
        ORDER BY total_count DESC
        LIMIT :limit
        """, nativeQuery = true)
    List<SearchQuery> findTopByPrefix(@Param("prefix") String prefix, @Param("limit") int limit);

    /**
     * Used by the batch writer to flush buffered counts in one round trip
     * per query (still called once per unique query in the batch, but each
     * call is a single UPDATE, not a SELECT-then-UPDATE via the entity manager).
     */
    @Modifying
    @Query("""
        UPDATE SearchQuery sq
        SET sq.totalCount = sq.totalCount + :increment,
            sq.recentCount = sq.recentCount + :increment,
            sq.lastSearched = :now,
            sq.updatedAt = :now
        WHERE sq.query = :query
        """)
    int incrementCount(@Param("query") String query,
                        @Param("increment") long increment,
                        @Param("now") LocalDateTime now);
}