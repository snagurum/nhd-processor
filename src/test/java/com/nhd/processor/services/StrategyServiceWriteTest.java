package com.nhd.processor.services;

import com.nhd.processor.config.ProcessorProperties;
import com.nhd.processor.jobs.services.DbPersistenceService;
import com.nhd.processor.models.StrategyPortfolio;
import com.nhd.processor.models.StrategyTrade;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestTemplate;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StrategyServiceWriteTest {

    private static final String BASE_URL = "http://localhost:8083/pf";
    private final RestTemplate http = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    private final StrategyService service = new StrategyService(new StrategyDataClient(http, BASE_URL + "/"));

    @Test
    void flushesBothStrategyDestinationsAndRetriesOnlyPendingRows() {
        var persistence = new DbPersistenceService(null, null, null, service, new ProcessorProperties(), null);
        var buffer = persistence.newBuffer();
        Map<String, Object> context = new HashMap<>();
        context.put("strategyPortfolioList", List.of(StrategyPortfolio.builder().strategyRunnerId(7L).build()));
        context.put("strategyTradeList", List.of(StrategyTrade.builder().strategyRunnerId(7L).build()));

        persistence.cacheData(buffer, context, "STRATEGY_PORTFOLIO, STRATEGY_TRADE");
        assertTrue(context.isEmpty());
        persistence.flushData(buffer, false);

        server.expect(requestTo(BASE_URL + "/api/v1/strategy-portfolios/bulk"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("[{\"id\":12}]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + "/api/v1/strategy-trades/bulk"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withServerError());
        assertThrows(HttpServerErrorException.class, () -> persistence.flushData(buffer, true));
        server.verify();
        server.reset();

        server.expect(requestTo(BASE_URL + "/api/v1/strategy-trades/bulk"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("[{\"id\":21}]", MediaType.APPLICATION_JSON));
        persistence.flushData(buffer, true);
        persistence.flushData(buffer, true);
        server.verify();
    }

    @Test
    void savesMixedTradeBatchWithWireFieldsAndReturnsIds() {
        server.expect(requestTo(BASE_URL + "/api/v1/strategy-trades/bulk"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$[0].type").value("BUY"))
            .andExpect(jsonPath("$[0].date").value("2026-11-20"))
            .andExpect(jsonPath("$[1].id").value(21))
            .andRespond(withSuccess("""
                [{"id":30,"strategyRunnerId":7,"type":"BUY","date":"2026-11-20"},
                 {"id":21,"strategyRunnerId":7,"type":"SELL","date":"2026-11-20"}]
                """, MediaType.APPLICATION_JSON));

        var saved = service.saveTrades(List.of(
            StrategyTrade.builder().strategyRunnerId(7L).tradeType("BUY")
                .executionDate(LocalDate.of(2026, 11, 20)).build(),
            StrategyTrade.builder().id(21L).strategyRunnerId(7L).tradeType("SELL").build()));

        assertEquals(30L, saved.get(0).getId());
        assertEquals("BUY", saved.get(0).getTradeType());
        assertEquals(21L, saved.get(1).getId());
        server.verify();
    }
    @Test
    void createsPortfolioUsingRunnerIdAndReturnsGeneratedId() {
        server.expect(requestTo(BASE_URL + "/api/v1/strategy-portfolios"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.strategyRunnerId").value(7))
            .andExpect(jsonPath("$.date").value("2026-11-18"))
            .andExpect(jsonPath("$.active").doesNotExist())
            .andRespond(withSuccess("""
                {"id":12,"strategyRunnerId":7,"date":"2026-11-18"}
                """, MediaType.APPLICATION_JSON));

        StrategyPortfolio saved = service.savePortfolio(StrategyPortfolio.builder()
            .strategyRunnerId(7L)
            .executionDate(LocalDate.of(2026, 11, 18))

            .build());

        assertEquals(12L, saved.getId());
        assertEquals(LocalDate.of(2026, 11, 18), saved.getExecutionDate());

        server.verify();
    }

    @Test
    void updatesTradeUsingTradeIdAndRunnerId() {
        server.expect(requestTo(BASE_URL + "/api/v1/strategy-trades/21"))
            .andExpect(method(HttpMethod.PUT))
            .andExpect(jsonPath("$.id").value(21))
            .andExpect(jsonPath("$.strategyRunnerId").value(7))
            .andExpect(jsonPath("$.ticker").value("ABC"))
            .andExpect(jsonPath("$.type").value("BUY"))
            .andRespond(withSuccess("""
                {"id":21,"strategyRunnerId":7,"ticker":"ABC","type":"BUY"}
                """, MediaType.APPLICATION_JSON));

        StrategyTrade saved = service.saveTrade(StrategyTrade.builder()
            .id(21L)
            .strategyRunnerId(7L)
            .ticker("ABC")
            .tradeType("BUY")
            .build());

        assertEquals("ABC", saved.getTicker());
        assertEquals("BUY", saved.getTradeType());
        server.verify();
    }
}
