package com.typeahead.dto;

public class SearchResponseDTO {
    private String message;

    public SearchResponseDTO() {}

    public SearchResponseDTO(String message) {
        this.message = message;
    }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}