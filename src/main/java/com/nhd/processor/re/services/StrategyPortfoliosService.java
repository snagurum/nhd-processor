package com.nhd.processor.re.services;

import com.nhd.processor.models.StockPrice;
import com.nhd.processor.models.StrategyPortfolio;
import com.nhd.processor.models.StrategyPortfolioBalance;
import com.nhd.processor.models.StrategyRunner;
import com.nhd.processor.models.StrategyTrade;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@UtilityClass
@Slf4j
public class StrategyPortfoliosService {

    Map<String, StockPrice> indexExecutionPrices(List<StockPrice> stockPriceList, LocalDate rebalanceDate) {
        return stockPriceList.stream()
            .filter(p -> rebalanceDate.equals(p.getPriceDate()))
            .filter(p -> p.getLtp() != null)
            .filter(p -> p.getLtp().compareTo(BigDecimal.ZERO) > 0)
            .distinct()
            .collect(Collectors.toMap(
                StockPrice::getTicker,
                Function.identity()
            ));
    }

    List<StrategyPortfolio> loadCurrentPortfolio(List<StrategyPortfolio> strategyPortfolioList,
            StrategyRunner strategyRunner) {
        return strategyPortfolioList.stream()
            .filter(portfolio -> Objects.equals(portfolio.getRebalanceDate(), strategyRunner.getLastCalibrationDate()))
            .collect(Collectors.toCollection(ArrayList::new));
    }

    BigDecimal findPreviousBalance(List<StrategyPortfolioBalance> strategyPortfolioBalanceList,
            StrategyRunner strategyRunner) {
        StrategyPortfolioBalance lastRebalance =
            strategyPortfolioBalanceList.stream()
                .filter(b -> Objects.equals(
                    b.getStrategyRunnerId(),
                    strategyRunner.getId()))
                .max(Comparator.comparing(
                    StrategyPortfolioBalance::getRebalanceDate))
                .orElse(null);

        BigDecimal previousBalance;

        if (lastRebalance != null) {
            previousBalance = lastRebalance.getBalance() != null
                ? lastRebalance.getBalance()
                : BigDecimal.ZERO;
        } else {
            previousBalance = strategyRunner.getInitialFund() != null
                ? strategyRunner.getInitialFund()
                : BigDecimal.ZERO;
        }
        return previousBalance;
    }

    Sales planSales(List<StrategyPortfolio> currentStrategyPortfolioList, List<String> exitingTickers,
            Map<String, StockPrice> stockPricesMap, StrategyRunner strategyRunner, LocalDate rebalanceDate) {
        Set<String> exitingTickerSet = new HashSet<>(exitingTickers);
        List<String> pendingSellTickers = new ArrayList<>();

        List<StrategyTrade> sellStrategyTrades =
            currentStrategyPortfolioList.stream()
                .filter(sp -> exitingTickerSet.contains(sp.getTicker()))
                .filter(sp -> {
                    StockPrice price = stockPricesMap.get(sp.getTicker());

                    if (price == null) {
                        pendingSellTickers.add(sp.getTicker());
                        return false;
                    }

                    return true;
                })
                .map(portfolio -> {
                    StockPrice price =
                        stockPricesMap.get(portfolio.getTicker());

                    return StrategyTrade.builder()
                        .ticker(portfolio.getTicker())
                        .quantity(portfolio.getQuantity())
                        .averagePrice(price.getLtp())
                        .executionDate(rebalanceDate)
                        .strategyRunnerId(strategyRunner.getId())
                        .tradeType("Sell")
                        .build();
                })
                .collect(Collectors.toCollection(ArrayList::new));
        return new Sales(sellStrategyTrades, pendingSellTickers);
    }

    BigDecimal tradeValue(List<StrategyTrade> trades) {
        return trades.stream()
            .map(trade -> trade.getAveragePrice().multiply(trade.getQuantity()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    List<String> findEligibleBuys(List<String> newPortfolioTickers,
            List<StrategyPortfolio> currentPortfolio, Map<String, StockPrice> stockPricesMap) {
        Set<String> currentTickerSet = currentPortfolio.stream()
            .map(StrategyPortfolio::getTicker)
            .collect(Collectors.toSet());
        Set<String> uniqueNewTickers = new LinkedHashSet<>(newPortfolioTickers);

        List<String> eligibleNewTickers = uniqueNewTickers.stream()
            .filter(ticker -> !currentTickerSet.contains(ticker))
            .filter(ticker -> stockPricesMap.containsKey(ticker))
            .collect(Collectors.toCollection(ArrayList::new));

        List<String> skippedBuyTickers = uniqueNewTickers.stream()
            .filter(ticker -> !currentTickerSet.contains(ticker))
            .filter(ticker -> !stockPricesMap.containsKey(ticker))
            .collect(Collectors.toCollection(ArrayList::new));

        log.info("Eligible new tickers = {}", eligibleNewTickers);
        log.info("Skipped buy tickers = {}", skippedBuyTickers);
        return eligibleNewTickers;
    }

    Purchases allocatePurchases(List<String> eligibleNewTickers, Map<String, StockPrice> stockPricesMap,
            BigDecimal availableValue, StrategyRunner strategyRunner, LocalDate rebalanceDate) {
        List<StrategyTrade> buyStrategyTrades = new ArrayList<>();
        List<StrategyPortfolio> newStrategyPortfolios = new ArrayList<>();

        if (!eligibleNewTickers.isEmpty()
                && availableValue.compareTo(BigDecimal.ZERO) > 0) {

            BigDecimal valuePerStock = availableValue.divide(
                BigDecimal.valueOf(eligibleNewTickers.size()),
                2,
                RoundingMode.DOWN
            );

            for (String ticker : eligibleNewTickers) {

                StockPrice stockPrice = stockPricesMap.get(ticker);
                BigDecimal price = stockPrice.getLtp();

                BigDecimal quantity = valuePerStock.divide(
                    price,
                    0,
                    RoundingMode.DOWN
                );

                if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
                    log.warn("Skipping buy: insufficient allocation for {}",
                        ticker);
                    continue;
                }

                BigDecimal cost = quantity.multiply(price);

                buyStrategyTrades.add(
                    StrategyTrade.builder()
                        .ticker(ticker)
                        .quantity(quantity)
                        .averagePrice(price)
                        .executionDate(rebalanceDate)
                        .strategyRunnerId(strategyRunner.getId())
                        .tradeType("Buy")
                        .build()
                );

                newStrategyPortfolios.add(
                    StrategyPortfolio.builder()
                        .ticker(ticker)
                        .quantity(quantity)
                        .averagePrice(price)
                        .rebalanceDate(rebalanceDate)
                        .executionDate(rebalanceDate)
                        .strategyRunnerId(strategyRunner.getId())
                        .build()
                );

                availableValue = availableValue.subtract(cost);
            }
        }
        return new Purchases(buyStrategyTrades, newStrategyPortfolios, availableValue);
    }

    List<StrategyPortfolio> retainUnsoldHoldings(List<StrategyPortfolio> currentStrategyPortfolioList,
            List<StrategyTrade> sellStrategyTrades, StrategyRunner strategyRunner, LocalDate rebalanceDate) {
        Set<String> successfullySoldTickers = sellStrategyTrades.stream()
            .map(StrategyTrade::getTicker)
            .collect(Collectors.toSet());

        return currentStrategyPortfolioList.stream()
                .filter(sp -> !successfullySoldTickers.contains(sp.getTicker()))
                .map(sp -> StrategyPortfolio.builder()
                    .ticker(sp.getTicker())
                    .quantity(sp.getQuantity())
                    .averagePrice(sp.getAveragePrice())
                    .rebalanceDate(rebalanceDate)
                    .executionDate(sp.getExecutionDate())
                    .strategyRunnerId(strategyRunner.getId())
                    .build())
                .collect(Collectors.toCollection(ArrayList::new));
    }

    BigDecimal portfolioValue(List<StrategyPortfolio> portfolios, List<StockPrice> stockPrices,
            LocalDate rebalanceDate) {
        Map<String, StockPrice> prices = stockPrices.stream()
            .filter(Objects::nonNull)
            .filter(price -> rebalanceDate.equals(price.getPriceDate()))
            .filter(price -> price.getLtp() != null && price.getLtp().signum() >= 0)
            .distinct()
            .collect(Collectors.toMap(StockPrice::getTicker, Function.identity()));
        BigDecimal total = BigDecimal.ZERO;
        for (StrategyPortfolio portfolio : portfolios) {
            if (!rebalanceDate.equals(portfolio.getRebalanceDate())) {
                continue;
            }
            StockPrice price = prices.get(portfolio.getTicker());
            if (price == null || portfolio.getQuantity() == null) {
                log.warn("Portfolio value unavailable: runner {}, rebalance date {}, ticker {}, quantity {}, exact-date price {}",
                    portfolio.getStrategyRunnerId(), rebalanceDate, portfolio.getTicker(),
                    portfolio.getQuantity(), price == null ? null : price.getLtp());
                return null;
            }
            total = total.add(portfolio.getQuantity().multiply(price.getLtp()));
        }
        return total;
    }

    StrategyPortfolioBalance recordBalance(StrategyRunner strategyRunner, LocalDate rebalanceDate,
            BigDecimal availableValue, BigDecimal sellTradeValue, BigDecimal buyTradeValue,
            List<StrategyTrade> buyStrategyTrades, List<StrategyTrade> sellStrategyTrades) {
        return StrategyPortfolioBalance.builder()
            .strategyRunnerId(strategyRunner.getId())
            .rebalanceDate(rebalanceDate)
            .balance(availableValue)
            .sellValue(sellTradeValue)
            .buyValue(buyTradeValue)
            .incomingTickers(String.join(", ", tradeTickers(buyStrategyTrades)))
            .outgoingTickers(String.join(", ", tradeTickers(sellStrategyTrades)))
            .build();
    }

    List<String> tradeTickers(List<StrategyTrade> trades) {
        return trades.stream().map(StrategyTrade::getTicker).toList();
    }

    record Sales(List<StrategyTrade> trades, List<String> pendingTickers) {}

    record Purchases(List<StrategyTrade> trades, List<StrategyPortfolio> portfolios,
            BigDecimal remainingCash) {}
}
