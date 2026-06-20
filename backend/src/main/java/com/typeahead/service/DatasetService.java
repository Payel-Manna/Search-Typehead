package com.typeahead.service;

import com.typeahead.entity.SearchQuery;
import com.typeahead.repository.SearchQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

@Service
@RequiredArgsConstructor
public class DatasetService {

    private final SearchQueryRepository repository;

    public void loadDataset() throws Exception {

        String filePath =
                "/home/payel-manna/Desktop/Typehead/dataset/user-ct-test-collection-02.txt";

        Map<String, Long> queryCounts = new HashMap<>();

        AtomicLong counter = new AtomicLong();

        System.out.println("Reading dataset...");

        Files.lines(Paths.get(filePath))
                .skip(1)
                .forEach(line -> {

                    long current = counter.incrementAndGet();

                    if(current % 100000 == 0){
                        System.out.println("Processed = " + current);
                    }

                    String[] parts = line.split("\t");

                    if(parts.length < 2){
                        return;
                    }

                    String query = parts[1]
                            .trim()
                            .toLowerCase();

                    if(query.isEmpty()){
                        return;
                    }

                    queryCounts.merge(
                            query,
                            1L,
                            Long::sum
                    );
                });

        System.out.println(
                "Unique Queries Found = "
                        + queryCounts.size()
        );

        List<SearchQuery> entities = new ArrayList<>();

        queryCounts.forEach((query,count)->{

            entities.add(
                    SearchQuery.builder()
                            .query(query)
                            .totalCount(count)
                            .recentCount(0L)
                            .createdAt(LocalDateTime.now())
                            .updatedAt(LocalDateTime.now())
                            .build()
            );
        });

        System.out.println("Saving to PostgreSQL...");

        repository.saveAll(entities);

        System.out.println("Dataset Load Complete");
    }
}
