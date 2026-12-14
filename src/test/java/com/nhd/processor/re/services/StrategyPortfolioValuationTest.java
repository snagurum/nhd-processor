package com.nhd.processor.re.services;

import com.nhd.processor.models.StockPrice;
import com.nhd.processor.models.StockStats;
import com.nhd.processor.models.StrategyPortfolio;
import com.nhd.processor.models.StrategyPortfolioBalance;
import com.nhd.processor.models.StrategyRunner;
import com.nhd.processor.models.StrategyTrade;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class StrategyPortfolioValuationTest {
    private final LocalDate date = LocalDate.of(2026, 12, 10);

    @Test
    void valuesOnlyTheMatchingRebalanceUsingExactDateLtp() {
        var holdings = List.of(holding("AAA", date, "1.25"), holding("BBB", date, "2"),
            holding("AAA", date.minusDays(1), "999"));
        var prices = List.of(price("AAA", date.minusDays(1), "999"), price("AAA", date, "10.1250"),
            price("AAA", date.plusDays(1), "999"), price("BBB", date, "3.50"));
        assertEquals(0, new BigDecimal("19.65625").compareTo(
            StrategyPortfoliosService.portfolioValue(holdings, prices, date)));
    }

    @Test
    void leavesIncompleteValuationsNullAndHandlesEmptyAndZeroPrices() {
        var holdings = List.of(holding("AAA", date, "2"));
        assertNull(StrategyPortfoliosService.portfolioValue(holdings,
            List.of(price("AAA", date.minusDays(1), "10")), date));
        assertNull(StrategyPortfoliosService.portfolioValue(
            List.of(StrategyPortfolio.builder().ticker("AAA").rebalanceDate(date).build()),
            List.of(price("AAA", date, "10")), date));
        assertEquals(0, StrategyPortfoliosService.portfolioValue(holdings,
            List.of(price("AAA", date, "0")), date).compareTo(BigDecimal.ZERO));
        assertEquals(BigDecimal.ZERO, StrategyPortfoliosService.portfolioValue(List.of(), List.of(), date));
    }

    @Test
    void bothRebalancersHandleIdenticalDuplicatePricesWithoutDoubleCountingValue() {
        for (boolean allOps : new boolean[] {false, true}) {
            var runner = StrategyRunner.builder().id(7L).lastCalibrationDate(date.minusDays(1))
                .initialFund(new BigDecimal("100")).build();
            var holdings = new ArrayList<>(List.of(holding("AAA", date.minusDays(1), "2")));
            var trades = new ArrayList<StrategyTrade>();
            var balances = new ArrayList<StrategyPortfolioBalance>();
            var prices = List.of(price("AAA", date, "7"), price("AAA", date, "7"));
            if (allOps) {
                RuleFunctions.rebalanceStrategyPortfoliosAllOps(
                    List.of(StockStats.builder().ticker("AAA").build()), prices, holdings, trades,
                    balances, runner, date);
            } else {
                RuleFunctions.rebalanceStrategyPortfolios(List.of(), prices, holdings, trades, balances,
                    runner, List.of("AAA"), List.of("AAA"), List.of(), List.of(), date);
            }
            assertEquals(new BigDecimal("14"), balances.get(0).getPortfolioValue());
            assertEquals(new BigDecimal("100"), balances.get(0).getBalance());
        }
    }

    private StrategyPortfolio holding(String ticker, LocalDate rebalanceDate, String quantity) {
        return StrategyPortfolio.builder().ticker(ticker).rebalanceDate(rebalanceDate)
            .executionDate(rebalanceDate).quantity(new BigDecimal(quantity))
            .averagePrice(new BigDecimal("5")).strategyRunnerId(7L).build();
    }

    private StockPrice price(String ticker, LocalDate priceDate, String ltp) {
        var price = new StockPrice();
        price.setTicker(ticker);
        price.setPriceDate(priceDate);
        price.setLtp(new BigDecimal(ltp));
        return price;
    }
}
