package com.nhd.processor.services;

import com.nhd.processor.models.Stock;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;

import jakarta.persistence.EntityNotFoundException;

import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class StockService {

    private final StocksDataClient client;

    public List<String> getAllActiveTickers() {
        return client.post(
            "/api/v1/active-tickers"
            ,Map.of()
            ,new ParameterizedTypeReference<List<String>>() {}
        );
    }

    public Stock getStockByTickerName(String tickerName) {
        return client.get("/api/v1/stock/?tickerName={tickerName}",
                new ParameterizedTypeReference<Stock>() {}, tickerName)
            .orElseThrow(() -> new EntityNotFoundException("Stock not found: " + tickerName));
    }
}
