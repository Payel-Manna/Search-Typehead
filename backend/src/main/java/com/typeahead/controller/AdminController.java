package com.typeahead.controller;

import com.typeahead.service.DatasetService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final DatasetService datasetService;

    @PostMapping("/load")
    public String loadDataset() throws Exception {

        datasetService.loadDataset();

        return "Dataset Loaded";
    }
}