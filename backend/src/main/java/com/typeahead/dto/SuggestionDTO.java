package com.typeahead.dto;

public class SuggestionDTO {
    private String query;
    private long count;

    public SuggestionDTO() {}

    public SuggestionDTO(String query, long count) {
        this.query = query;
        this.count = count;
    }

    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }

    public long getCount() { return count; }
    public void setCount(long count) { this.count = count; }
}