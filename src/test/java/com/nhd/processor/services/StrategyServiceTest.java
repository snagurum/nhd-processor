package com.nhd.processor.services;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import org.junit.jupiter.api.Test;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StrategyServiceTest {

    private static final String BASE_URL = "http://localhost:8083/pf";
    private final RestTemplate http = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    private final StrategyService service = new StrategyService(new StrategyDataClient(http, BASE_URL + "/"));

    @Test
    void fetchesPortfoliosAndTradesUsingTheMatchingRunnerId() {
        String runners = """
            [{"id":7,"name":"Other"},{"id":12,"name":"Momentum","rebalanceValue":5}]
            """;
        expectGet("/api/v1/strategy-runner", runners);
        expectGet("/api/v1/strategy-portfolios?strategyRunnerId=12", """
            [{"id":20,"ticker":"ABC","strategyRunnerId":12}]
            """);
        expectGet("/api/v1/strategy-runner", runners);
        expectGet("/api/v1/strategy-trades?strategyRunnerId=12", """
            [{"id":21,"ticker":"XYZ","strategyRunnerId":12}]
            """);

        assertEquals("ABC", service.getStrategyPortfolios("Momentum").get(0).getTicker());
        assertEquals("XYZ", service.getStrategyTrades("Momentum").get(0).getTicker());
        server.verify();
    }

    @Test
    void doesNotFetchRecordsWhenRunnerNameIsMissingOrAmbiguous() {
        expectGet("/api/v1/strategy-runner", "[]");
        expectGet("/api/v1/strategy-runner", """
            [{"id":12,"name":"Momentum"},{"id":13,"name":"Momentum"}]
            """);

        assertTrue(service.getStrategyPortfolios("Missing").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.getStrategyTrades("Momentum"));
        server.verify();
    }

    @Test
    void deletesRunnerRecordsAndAcceptsNoContentResponse() {
        server.expect(requestTo(BASE_URL + "/api/v1/strategy-runner/12/records"))
            .andExpect(method(HttpMethod.DELETE))
            .andRespond(withStatus(HttpStatus.NO_CONTENT));

        service.deleteStrategyRecords(12L);

        server.verify();
    }

    @Test
    void propagatesMissingRunnerErrorFromDelete() {
        server.expect(requestTo(BASE_URL + "/api/v1/strategy-runner/99/records"))
            .andExpect(method(HttpMethod.DELETE))
            .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThrows(HttpClientErrorException.NotFound.class, () -> service.deleteStrategyRecords(99L));
        server.verify();
    }

    @Test
    void rejectsInvalidRunnerIdBeforeSendingDelete() {
        assertThrows(IllegalArgumentException.class, () -> service.deleteStrategyRecords(null));
        assertThrows(IllegalArgumentException.class, () -> service.deleteStrategyRecords(0L));
        assertThrows(IllegalArgumentException.class, () -> service.deleteStrategyRecords(-1L));
        server.verify();
    }
    private void expectGet(String path, String body) {
        server.expect(requestTo(BASE_URL + path))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }
}
