package com.typeahead.controller;

import com.typeahead.dto.SuggestionDTO;
import com.typeahead.service.SuggestionService;
import com.typeahead.service.TrendingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@CrossOrigin(origins = "*") // tighten in prod; fine for assignment/local dev
public class SuggestionController {

    private final SuggestionService suggestionService;
    private final TrendingService trendingService;

    @Autowired
    public SuggestionController(SuggestionService suggestionService, TrendingService trendingService) {
        this.suggestionService = suggestionService;
        this.trendingService = trendingService;
    }

    @GetMapping("/suggest")
    public List<SuggestionDTO> suggest(@RequestParam("q") String prefix) {
        return suggestionService.getSuggestions(prefix);
    }

    @GetMapping("/trending")
    public List<SuggestionDTO> trending() {
        return trendingService.getTrending(10);
    }
}