package com.nhd.processor.services;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Objects;

@Component
public class StrategyDataClient {

    private final RestTemplate http;
    private final String baseUrl;

    public StrategyDataClient(RestTemplate http, @Value("${app.portfolio.url}") String baseUrl) {
        this.http = http;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
    }

    public <T> T get(String path, ParameterizedTypeReference<T> type, Object... uriVariables) {
        return Objects.requireNonNull(
            http.exchange(baseUrl + path, HttpMethod.GET, null, type, uriVariables).getBody(),
            "Empty nhd-portfolio response");
    }

    public void delete(String path, Object... uriVariables) {
        http.delete(baseUrl + path, uriVariables);
    }
    public <T> T save(String path, Long id, T body, Class<T> responseType) {
        String url = baseUrl + path;
        T saved = id == null
            ? http.postForObject(url, body, responseType)
            : http.exchange(url + "/{id}", HttpMethod.PUT, new HttpEntity<>(body), responseType, id).getBody();
        return Objects.requireNonNull(saved, "Empty nhd-portfolio response");
    }

    public <T> List<T> saveAll(String path, List<T> rows, ParameterizedTypeReference<List<T>> responseType) {
        Objects.requireNonNull(rows, "Records are required");
        if (rows.isEmpty()) {
            return List.of();
        }
        return Objects.requireNonNull(
            http.exchange(baseUrl + path, HttpMethod.POST, new HttpEntity<>(rows), responseType).getBody(),
            "Empty nhd-portfolio response");
    }
}
