package com.nhd.processor.re.services;

import com.nhd.processor.models.StockPrice;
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

class StrategyPortfoliosServiceTest {

    @Test
    void reinvestsSaleProceedsAndRetainsUnpricedHoldings() {
        LocalDate date = LocalDate.of(2026, 12, 10);
        LocalDate previousDate = date.minusDays(1);
        var runner = StrategyRunner.builder().id(7L).lastCalibrationDate(previousDate)
            .initialFund(new BigDecimal("100")).build();
        var portfolios = new ArrayList<>(List.of(
            StrategyPortfolio.builder().ticker("SELL").quantity(new BigDecimal("2"))
                .rebalanceDate(previousDate).executionDate(previousDate).build(),
            StrategyPortfolio.builder().ticker("PENDING").quantity(BigDecimal.ONE)
                .rebalanceDate(previousDate).executionDate(previousDate).build()));
        var trades = new ArrayList<StrategyTrade>();
        var balances = new ArrayList<StrategyPortfolioBalance>();

        RuleFunctions.rebalanceStrategyPortfolios(List.of(),
            List.of(price("SELL", date, "10"), price("BUY", date, "35"), price("PENDING", previousDate, "50")),
            portfolios, trades, balances, runner, List.of("SELL", "PENDING"), List.of("BUY"),
            List.of("BUY", "BUY"), List.of("SELL", "PENDING"), date);

        assertEquals(List.of("Sell", "Buy"), trades.stream().map(StrategyTrade::getTradeType).toList());
        assertEquals(new BigDecimal("3"), trades.get(1).getQuantity());
        assertEquals(List.of("BUY", "PENDING"), portfolios.stream().map(StrategyPortfolio::getTicker).toList());
        assertEquals(previousDate, portfolios.get(1).getExecutionDate());
        assertEquals(new BigDecimal("15"), balances.get(0).getBalance());
        assertEquals(date, runner.getLastCalibrationDate());
    }

    private StockPrice price(String ticker, LocalDate date, String amount) {
        var price = new StockPrice();
        price.setTicker(ticker);
        price.setPriceDate(date);
        price.setLtp(new BigDecimal(amount));
        return price;
    }
}
