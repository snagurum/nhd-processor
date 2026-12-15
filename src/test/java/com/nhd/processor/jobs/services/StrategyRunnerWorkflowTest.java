package com.nhd.processor.jobs.services;

import com.nhd.processor.config.ProcessorProperties;
import com.nhd.processor.controllers.JobController;
import com.nhd.processor.dto.RuleDTO;
import com.nhd.processor.models.StockPrice;
import com.nhd.processor.models.StrategyPortfolio;
import com.nhd.processor.models.StrategyRunner;
import com.nhd.processor.models.StrategyTrade;
import com.nhd.processor.models.TickerList;
import com.nhd.processor.re.services.RuleEngineService;
import com.nhd.processor.services.RuleService;
import com.nhd.processor.services.StockPriceService;
import com.nhd.processor.services.StrategyService;
import com.nhd.processor.services.TickerListService;

import org.springframework.http.HttpStatus;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StrategyRunnerWorkflowTest {

    @Test
    void loadsExactDatePricesForRetainedHoldingsOutsideCandidateUniverse() {
        var prices = mock(StockPriceService.class);
        var strategies = mock(StrategyService.class);
        var loader = new RuleEngineDataLoader("http://localhost", null, prices, null, null,
            strategies, null, null, new ProcessorProperties(), null);
        var date = LocalDate.of(2024, 4, 18);
        var previous = date.minusMonths(1);
        var runner = StrategyRunner.builder().name("DP").lastCalibrationDate(previous).build();
        var candidate = new StockPrice();
        candidate.setTicker("NEW");
        candidate.setPriceDate(date);
        var retained = new StockPrice();
        retained.setTicker("UPL");
        retained.setPriceDate(date);
        var future = new StockPrice();
        future.setTicker("UPL");
        future.setPriceDate(date.plusDays(1));
        when(prices.getStockPricesFromDate(date, List.of("NEW"))).thenReturn(List.of(candidate));
        when(prices.getStockPricesFromDate(date, List.of("UPL"))).thenReturn(List.of(retained, future));
        when(strategies.getStrategyPortfolios("DP")).thenReturn(List.of(
            StrategyPortfolio.builder().ticker("UPL").rebalanceDate(previous).build(),
            StrategyPortfolio.builder().ticker("NEW").rebalanceDate(previous).build(),
            StrategyPortfolio.builder().ticker("SOLD").rebalanceDate(previous.minusMonths(1)).build()));
        var rule = new RuleDTO();
        rule.setSourceTables("STOCK_PRICE,STRATEGY_PORTFOLIO");
        Map<String, Object> context = new HashMap<>();
        context.put("strategyRunner", runner);

        loader.loadSourceTableDataForFromDate(context, rule, date, List.of("NEW"), "Nifty50");

        assertEquals(List.of(candidate, retained), context.get("stockPriceList"));
        verify(prices).getStockPricesFromDate(date, List.of("UPL"));
    }

    @Test
    void loadsOneCompleteContextPerTickerWithThreeSources() {
        var prices = mock(StockPriceService.class);
        var loader = spy(new RuleEngineDataLoader("http://localhost", null, prices, null, null,
            null, null, null, new ProcessorProperties(), null));
        var rule = new RuleDTO();
        rule.setSourceTables("STOCK_PRICE,df,TRADING_DATES");
        rule.setDestinationTable("STOCK_STATS");
        var date = LocalDate.of(2025, 1, 6);
        doReturn(Map.of(date, date)).when(loader).getDistinctTradingDates();

        var contexts = loader.loadSourceDestDataForTickers(rule, List.of("ADOR", "AFFLE"), date);

        assertEquals(2, contexts.size());
        for (var context : contexts) {
            assertTrue(context.keySet().containsAll(List.of("stockPriceList", "df", "tradingDatesList", "stockStatsList")));
        }
    }

    @ParameterizedTest
    @CsvSource({"WEEKLY, 1", "MONTHLY, 5"})
    void movesScheduledSundayToNextTradingDateAndPersistsBothOutputs(String period, int value) {
        var rules = mock(RuleService.class);
        var engine = mock(RuleEngineService.class);
        var strategyService = mock(StrategyService.class);
        var properties = new ProcessorProperties();
        var loader = spy(new RuleEngineDataLoader("http://localhost", null, null, null, null,
            strategyService, null, null, properties, null));
        var persistence = new DbPersistenceService(null, null, null, strategyService, properties, null);
        var tickerLists = mock(TickerListService.class);
        var tickerList = new TickerList();
        tickerList.setTickerList("TCS,INFY");
        var etl = new ETLEngineService(rules, engine, loader, persistence, null, strategyService, properties, tickerLists);
        var controller = new JobController(null, etl, Runnable::run);

        LocalDate tradingDate = LocalDate.of(2025, 1, 6);
        when(tickerLists.getTickerList("Nifty50", tradingDate)).thenReturn(Optional.of(tickerList));
        var runner = StrategyRunner.builder().id(7L).ruleName(" rebalance ")
            .name("Momentum")
            .tickerListName("Nifty50")
            .rebalancePeriod(period).rebalanceValue(value)
            .startDate(tradingDate.minusDays(2)).endDate(tradingDate.minusDays(1)).build();
        var rule = new RuleDTO();
        rule.setType("STRATEGY");
        rule.setSourceTables("STRATEGY_PORTFOLIO");
        rule.setDestinationTable("STRATEGY_PORTFOLIO, STRATEGY_TRADE");
        when(rules.findRuleByName("rebalance")).thenReturn(Optional.of(rule));
        doReturn(Map.of(tradingDate, tradingDate, tradingDate.plusDays(1), tradingDate.plusDays(1)))
            .when(loader).getDistinctTradingDates();

        var existingPortfolio = StrategyPortfolio.builder().id(12L).strategyRunnerId(runner.getId()).build();
        when(strategyService.getStrategyPortfolios("Momentum")).thenReturn(List.of(existingPortfolio));
        var portfolio = StrategyPortfolio.builder().strategyRunnerId(runner.getId()).build();
        var trade = StrategyTrade.builder().strategyRunnerId(runner.getId()).build();
        when(strategyService.savePortfolios(anyList())).thenAnswer(invocation -> {
            assertEquals(List.of(portfolio), invocation.getArgument(0));
            return List.of(portfolio);
        });
        when(strategyService.saveTrades(anyList())).thenAnswer(invocation -> {
            assertEquals(List.of(trade), invocation.getArgument(0));
            return List.of(trade);
        });
        doAnswer(invocation -> {
            Map<String, Object> context = invocation.getArgument(0);
            assertSame(runner, context.get("strategyRunner"));
            assertEquals(tradingDate, context.get("priceDate"));
            assertEquals(List.of(existingPortfolio), context.put("strategyPortfolioList", List.of(portfolio)));
            assertTrue(((List<?>) context.put("strategyTradeList", List.of(trade))).isEmpty());
            return null;
        }).when(engine).executeRule(anyMap(), eq(rule));

        assertEquals(HttpStatus.OK, controller.strategyRunner(runner).getStatusCode());
        verify(engine).executeRule(anyMap(), eq(rule));
        verify(loader).loadSourceTableDataForFromDate(anyMap(), eq(rule), eq(tradingDate),
            eq(List.of("TCS", "INFY")), eq("Nifty50"));
        verify(strategyService).savePortfolios(anyList());
        verify(strategyService).saveTrades(anyList());
    }
}
