package com.nhd.processor.controllers;

import com.nhd.processor.models.TickerList;
import com.nhd.processor.repository.TickerListRepository;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

@RestController
@RequestMapping("/api/v1/ticker-list")
public class TickerListController {
    private static final Logger log = LoggerFactory.getLogger(TickerListController.class);

    private final TickerListRepository tickerListRepository;

    public TickerListController(
            TickerListRepository tickerListRepository) {
        this.tickerListRepository = tickerListRepository;
    }

    @GetMapping
    public ResponseEntity<List<TickerList>> getAllTickerLists() {
        return ResponseEntity.ok(
            tickerListRepository.findAll()
        );
    }
}
