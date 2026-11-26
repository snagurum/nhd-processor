package com.nhd.processor.re.services;

import com.nhd.processor.models.StockPrice;
import com.nhd.processor.models.StockStats;
import com.nhd.processor.models.StrategyPortfolio;
import com.nhd.processor.models.StrategyPortfolioBalance;
import com.nhd.processor.models.StrategyRunner;
import com.nhd.processor.models.StrategyTrade;

import lombok.experimental.UtilityClass;

import org.mvel2.MVEL;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;

@UtilityClass
public class RuleFunctions {
    private static final Logger log = LoggerFactory.getLogger(RuleFunctions.class);

    private static final DateTimeFormatter DF_DDMMMYYYY =
            DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH);

    public static <T> List<T> topBy(List<T> items, String field, int count) {
        List<T> result = new ArrayList<>();
        if (count <= 0) {
            return result;
        }

        for (T item : items) {
            if (item != null && MVEL.getProperty(field, item) != null) {
                result.add(item);
            }
        }

        Comparator<T> byValue = Comparator.comparing(
                item -> new BigDecimal(MVEL.getProperty(field, item).toString()));
        result.sort(byValue.reversed());

        return new ArrayList<>(result.subList(0, Math.min(count, result.size())));
    }

    public static <T> List<T> subtractList(List<T> listA, List<T> listB) {
        Set<T> setB = new HashSet<>(listB);
        return listA.stream()
                .filter(element -> !setB.contains(element))
                .collect(Collectors.toList());
    }

    public static <T> List<T> filter(List<T> items, String field, String operator, Object value) {
        String operation = switch (operator.trim().toLowerCase(Locale.ROOT)) {
            case "==", "equals" -> "==";
            case "!=", "notequals" -> "!=";
            case "<", "lessthan" -> "<";
            case ">", "greaterthan" -> ">";
            case "<=", "lessthanorequal" -> "<=";
            case ">=", "greaterthanorequal" -> ">=";
            default -> throw new IllegalArgumentException("Unsupported filter operator: " + operator);
        };
        if (value == null) {
            return Collections.emptyList();
        }
        if (value instanceof String && !operation.equals("==") && !operation.equals("!=")) {
            throw new IllegalArgumentException("String filters support only Equals and NotEquals");
        }

        if (!(value instanceof Number) && !(value instanceof String) && !(value instanceof LocalDate)) {
            throw new IllegalArgumentException("Filter value must be a number, string, or LocalDate");
        }

        IntPredicate matches = switch (operation) {
            case "==" -> comparison -> comparison == 0;
            case "!=" -> comparison -> comparison != 0;
            case "<" -> comparison -> comparison < 0;
            case ">" -> comparison -> comparison > 0;
            case "<=" -> comparison -> comparison <= 0;
            case ">=" -> comparison -> comparison >= 0;
            default -> throw new IllegalArgumentException("Unsupported filter operator: " + operator);
        };
        BigDecimal threshold = value instanceof Number ? new BigDecimal(value.toString()) : null;
        List<T> result = new ArrayList<>();
        for (T item : items) {
            if (item == null) continue;
            Object property = MVEL.getProperty(field, item);
            if (threshold != null && property instanceof Number number) {
                if (matches.test(new BigDecimal(number.toString()).compareTo(threshold))) {
                    result.add(item);
                }
            } else if (value instanceof String text && property instanceof String fieldValue) {
                if (matches.test(fieldValue.compareTo(text))) {
                    result.add(item);
                }
            } else if (property instanceof LocalDate fieldDate) {
                LocalDate targetDate = (value instanceof LocalDate d) ? d : LocalDate.parse(value.toString());
                if (matches.test(fieldDate.compareTo(targetDate))) {
                    result.add(item);
                }
            }
        }
        return result;
    }

    public static <T> List<T> filterByField(List<T> items, String field, String operator, String compareField) {
        String operation = switch (operator.trim().toLowerCase(Locale.ROOT)) {
            case "==", "equals" -> "==";
            case "!=", "notequals" -> "!=";
            case "<", "lessthan" -> "<";
            case ">", "greaterthan" -> ">";
            case "<=", "lessthanorequal" -> "<=";
            case ">=", "greaterthanorequal" -> ">=";
            default -> throw new IllegalArgumentException("Unsupported filter operator: " + operator);
        };

        IntPredicate matches = switch (operation) {
            case "==" -> comparison -> comparison == 0;
            case "!=" -> comparison -> comparison != 0;
            case "<" -> comparison -> comparison < 0;
            case ">" -> comparison -> comparison > 0;
            case "<=" -> comparison -> comparison <= 0;
            case ">=" -> comparison -> comparison >= 0;
            default -> throw new IllegalArgumentException("Unsupported filter operator: " + operator);
        };

        List<T> result = new ArrayList<>();
        for (T item : items) {
            if (item == null) continue;

            Object leftValue = MVEL.getProperty(field, item);
            Object rightValue = MVEL.getProperty(compareField, item);

            if (leftValue instanceof Number leftNum && rightValue instanceof Number rightNum) {
                BigDecimal leftDecimal = new BigDecimal(leftNum.toString());
                BigDecimal rightDecimal = new BigDecimal(rightNum.toString());
                if (matches.test(leftDecimal.compareTo(rightDecimal))) {
                    result.add(item);
                }
            } else if (leftValue instanceof String leftStr && rightValue instanceof String rightStr) {
                if (!operation.equals("==") && !operation.equals("!=")) {
                    throw new IllegalArgumentException("String filters support only Equals and NotEquals");
                }
                if (matches.test(leftStr.compareTo(rightStr))) {
                    result.add(item);
                }
            }
        }
        return result;
    }


    public static <T> Map<Object, T> mapBy(List<T> items, String field) {
        Map<Object, T> result = new LinkedHashMap<>();
        for (T item : items) {
            if (item != null) {
                Object key = MVEL.getProperty(field, item);
                if (key != null) {
                    result.put(key, item);
                }
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    public static <T, R> List<R> extractField(List<T> items, String field) {
        if (items == null) {
            return new ArrayList<>();
        }

        List<R> result = new ArrayList<>();
        for (T item : items) {
            if (item == null) {
                continue;
            }

            Object value = MVEL.getProperty(field, item);
            if (value != null) {
                result.add((R) value);
            }
        }
        return result;
    }

    public static void logInfo(String message, List<?> args) {
        log.info(message, args.toArray());
    }

    public static void logWarn(String message, List<?> args) {
        log.warn(message, args.toArray());
    }

    public static void logTrace(String message, List<?> args) {
        log.trace(message, args.toArray());
    }

    public static LocalDate parseDate_ddMonyyyy(String value) {
        return value == null ? null : LocalDate.parse(value, DF_DDMMMYYYY);
    }

    public static List<StockStats> findNewStockStats(List<StockStats> stockStatsList,
            List<StrategyPortfolio> portfolioList) {
        Set<Object> heldTickers = mapBy(portfolioList, "ticker").keySet();
        return stockStatsList.stream()
            .filter(Objects::nonNull)
            .filter(stock -> stock.getTicker() != null && !heldTickers.contains(stock.getTicker()))
            .collect(Collectors.toCollection(ArrayList::new));
    }

    public static List<StrategyPortfolio> findPortfoliosToRedeem(List<StrategyPortfolio> portfolioList,
            List<StockStats> stockStatsList) {
        Set<Object> selectedTickers = mapBy(stockStatsList, "ticker").keySet();
        return portfolioList.stream()
            .filter(Objects::nonNull)
            .filter(portfolio -> portfolio.getTicker() != null && !selectedTickers.contains(portfolio.getTicker()))
            .collect(Collectors.toCollection(ArrayList::new));
    }

    public static StrategyTrade createStrategyTrade(StockPrice stockPrice, Number quantity,
             String tradeType, StrategyRunner strategyRunner) {
        return StrategyTrade.builder()
            .ticker(stockPrice.getTicker())
            .quantity(new BigDecimal(quantity.toString()))
            .averagePrice(stockPrice.getLtp())
            .executionDate(stockPrice.getPriceDate())
            .strategyRunnerId(strategyRunner.getId())
            .tradeType(tradeType)
            .build();
    }

    public static StrategyPortfolio createStrategyPortfolio(StockPrice stockPrice, Number quantity,
            StrategyRunner strategyRunner, StrategyPortfolio strategyPortfolio) {
        return StrategyPortfolio.builder()
            // .id(strategyPortfolio == null ? null : strategyPortfolio.getId())
            .ticker(strategyPortfolio != null ? strategyPortfolio.getTicker(): stockPrice.getTicker())
            .quantity(strategyPortfolio != null ? strategyPortfolio.getQuantity(): new BigDecimal(quantity.toString()))
            .averagePrice(strategyPortfolio != null ? strategyPortfolio.getAveragePrice(): stockPrice.getLtp())
            .executionDate(strategyPortfolio != null ? strategyPortfolio.getExecutionDate(): stockPrice.getPriceDate())
            .strategyRunnerId(strategyRunner.getId())
            .build();
    }

    public static void rebalanceStrategyPortfoliosAllOps(
        List<StockStats> newStockStatsList
        , List<StockPrice> stockPriceList
        , List<StrategyPortfolio> strategyPortfolioList
        , List<StrategyTrade> strategyTradeList
        , List<StrategyPortfolioBalance> strategyPortfolioBalanceList
        , StrategyRunner strategyRunner
        , LocalDate priceDate){

        LocalDate executionPriceDate = priceDate;
        Map<String, StockPrice> stockPricesMap = stockPriceList.stream()
            .collect(Collectors.toMap(
                StockPrice::getTicker,
                Function.identity()
            ));

        List<StrategyPortfolio> currentStrategyPortfolioList = strategyPortfolioList.stream()
            .filter(sp -> sp.getRebalanceDate().equals(strategyRunner.getLastCalibrationDate()))
            .collect(Collectors.toCollection(ArrayList::new));

        List<String> currentPortfolioTickers = currentStrategyPortfolioList.stream()
            .filter(sp -> sp.getRebalanceDate().equals(strategyRunner.getLastCalibrationDate()))
            .map(StrategyPortfolio::getTicker)
            .collect(Collectors.toCollection(ArrayList::new));
        log.info("Current Portfolio tickers = {}", currentPortfolioTickers );

        List<String> targetTickers = newStockStatsList.stream()
            .map(StockStats::getTicker)
            .collect(Collectors.toCollection(ArrayList::new));
        log.info("incoming tickers = {}", targetTickers );

        List<String> newPortfolioTickers = targetTickers.stream()
            .filter( ticker -> !currentPortfolioTickers.contains(ticker))
            .collect(Collectors.toCollection(ArrayList::new));
            log.info("new tickers = {}", newPortfolioTickers );

        List<String> exitingTickers = currentPortfolioTickers.stream()
            .filter(ticker -> !targetTickers.contains(ticker))
            .collect(Collectors.toCollection(ArrayList::new));
            log.info("outgoing tickers = {}", exitingTickers );

        StrategyPortfolioBalance lastRebalance = strategyPortfolioBalanceList.stream()
            .max(Comparator.comparing(StrategyPortfolioBalance::getRebalanceDate))
            .orElse(null);

        List<StrategyTrade> sellStrategyTrades = currentStrategyPortfolioList.stream()
            .filter(portfolio -> exitingTickers.contains(portfolio.getTicker()))
            .map(portfolio ->{
                StrategyTrade strategyTrade = StrategyTrade.builder()
                .ticker(portfolio.getTicker())
                .quantity(portfolio.getQuantity())
                .averagePrice(stockPricesMap.get(portfolio.getTicker()).getLtp())
                .executionDate(stockPricesMap.get(portfolio.getTicker()).getPriceDate())
                .strategyRunnerId(strategyRunner.getId())
                .tradeType("Sell")
                .build();
                return strategyTrade;
            }).collect(Collectors.toCollection(ArrayList::new));

        BigDecimal tradedValue = sellStrategyTrades.stream()
            .map(trade -> trade.getAveragePrice().multiply(trade.getQuantity()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        log.info("Rebalance date = {}: traded value = {}, balance = {}",executionPriceDate, tradedValue, lastRebalance);

        BigDecimal availableValue = (lastRebalance != null && lastRebalance.getBalance() != null)
                ? tradedValue.add(lastRebalance.getBalance())
                : tradedValue.add(strategyRunner.getInitialFund());

        BigDecimal valuePerStock = null;
        List<StrategyTrade> buyStrategyTrades = new ArrayList<>();
        List<StrategyPortfolio> newStrategyPortfolios = new ArrayList<>();

        if (!newPortfolioTickers.isEmpty() && availableValue.compareTo(BigDecimal.ZERO) > 0) {
            valuePerStock = availableValue.divide(
                    BigDecimal.valueOf(newPortfolioTickers.size()),
                    2,
                    RoundingMode.DOWN
            );
            log.info("available balance = {}, valuePerSTock = {}", availableValue, valuePerStock);
            for (String ticker : newPortfolioTickers) {
                StockPrice stockPrice = stockPricesMap.get(ticker);
                BigDecimal quantity = valuePerStock.divide(stockPrice.getLtp(), 0, RoundingMode.DOWN);
                log.info("buying stock = {}, {} stocks at price {}",ticker, quantity, stockPrice.getLtp());
                if (quantity.compareTo(BigDecimal.ZERO) > 0) {
                    buyStrategyTrades.add(
                        StrategyTrade.builder()
                            .ticker(ticker)
                            .quantity(quantity)
                            .averagePrice(stockPrice.getLtp())
                            .executionDate(executionPriceDate)
                            .strategyRunnerId(strategyRunner.getId())
                            .tradeType("Buy")
                            .build()
                        );
                    newStrategyPortfolios.add(
                        StrategyPortfolio.builder()
                            .ticker(ticker)
                            .quantity(quantity)
                            .averagePrice(stockPrice.getLtp())
                            .rebalanceDate(stockPrice.getPriceDate())
                            .executionDate(stockPrice.getPriceDate())
                            .strategyRunnerId(strategyRunner.getId())
                            .build()
                    );
                    BigDecimal cost = quantity.multiply(stockPrice.getLtp());
                    availableValue = availableValue.subtract(cost);
                }
            }
        }

        StrategyPortfolioBalance strategyPortfolioBalance = StrategyPortfolioBalance.builder()
            .strategyRunnerId(strategyRunner.getId())
            .rebalanceDate(executionPriceDate)
            .balance(availableValue)
            .incomingTickers(String.join(", ", newPortfolioTickers))
            .outgoingTickers(String.join(", ", exitingTickers))
            .build();
        log.info("available balance = {}", availableValue);

        List<StrategyPortfolio> retainingStrategyPortfolios = currentStrategyPortfolioList.stream()
            .filter(sp -> !exitingTickers.contains(sp.getTicker()))
            .map(sp -> {
                StrategyPortfolio strategyPortfolio = StrategyPortfolio.builder()
                .ticker(sp.getTicker())
                .quantity(sp.getQuantity())
                .averagePrice(sp.getAveragePrice())
                .rebalanceDate(executionPriceDate)
                .executionDate(sp.getExecutionDate())
                .strategyRunnerId(strategyRunner.getId())
                .build();
                return strategyPortfolio;
            }).collect(Collectors.toCollection(ArrayList::new));

        strategyTradeList.clear();
        strategyPortfolioList.clear();

        strategyTradeList.addAll(sellStrategyTrades);
        strategyTradeList.addAll(buyStrategyTrades);
        strategyPortfolioList.addAll(newStrategyPortfolios);
        strategyPortfolioList.addAll(retainingStrategyPortfolios);
        strategyPortfolioBalanceList.add(strategyPortfolioBalance);
        strategyRunner.setLastCalibrationDate(executionPriceDate);

    }

    public static void rebalanceStrategyPortfolios(
        List<StockStats> newStockStatsList
        , List<StockPrice> stockPriceList
        , List<StrategyPortfolio> strategyPortfolioList
        , List<StrategyTrade> strategyTradeList
        , List<StrategyPortfolioBalance> strategyPortfolioBalanceList
        , StrategyRunner strategyRunner
        , List<String> currentPortfolioTickers
        , List<String> incomingTickers
        , List<String> newPortfolioTickers
        , List<String> exitingTickers
        , LocalDate priceDate){

        LocalDate executionPriceDate = priceDate;
        Map<String, StockPrice> stockPricesMap = stockPriceList.stream()
            .collect(Collectors.toMap(
                StockPrice::getTicker,
                Function.identity()
            ));

        List<StrategyPortfolio> currentStrategyPortfolioList = strategyPortfolioList.stream()
            .filter(sp -> sp.getRebalanceDate().equals(strategyRunner.getLastCalibrationDate()))
            .collect(Collectors.toCollection(ArrayList::new));

        StrategyPortfolioBalance lastRebalance = strategyPortfolioBalanceList.stream()
            .max(Comparator.comparing(StrategyPortfolioBalance::getRebalanceDate))
            .orElse(null);

        List<StrategyTrade> sellStrategyTrades = currentStrategyPortfolioList.stream()
            .filter(portfolio -> exitingTickers.contains(portfolio.getTicker()))
            .map(portfolio ->{
                StrategyTrade strategyTrade = StrategyTrade.builder()
                .ticker(portfolio.getTicker())
                .quantity(portfolio.getQuantity())
                .averagePrice(stockPricesMap.get(portfolio.getTicker()).getLtp())
                .executionDate(stockPricesMap.get(portfolio.getTicker()).getPriceDate())
                .strategyRunnerId(strategyRunner.getId())
                .tradeType("Sell")
                .build();
                return strategyTrade;
            }).collect(Collectors.toCollection(ArrayList::new));

        BigDecimal sellTradeValue = sellStrategyTrades.stream()
            .map(trade -> trade.getAveragePrice().multiply(trade.getQuantity()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        log.info("Rebalance date = {}: traded value = {}, balance = {}",executionPriceDate, sellTradeValue, lastRebalance);

        BigDecimal availableValue = (lastRebalance != null && lastRebalance.getBalance() != null)
                ? sellTradeValue.add(lastRebalance.getBalance())
                : sellTradeValue.add(strategyRunner.getInitialFund());

        BigDecimal valuePerStock = null;
        List<StrategyTrade> buyStrategyTrades = new ArrayList<>();
        List<StrategyPortfolio> newStrategyPortfolios = new ArrayList<>();

        if (!newPortfolioTickers.isEmpty() && availableValue.compareTo(BigDecimal.ZERO) > 0) {
            valuePerStock = availableValue.divide(
                    BigDecimal.valueOf(newPortfolioTickers.size()),
                    2,
                    RoundingMode.DOWN
            );
            log.info("available balance = {}, valuePerSTock = {}", availableValue, valuePerStock);
            for (String ticker : newPortfolioTickers) {
                StockPrice stockPrice = stockPricesMap.get(ticker);
                BigDecimal quantity = valuePerStock.divide(stockPrice.getLtp(), 0, RoundingMode.DOWN);
                log.info("buying stock = {}, {} stocks at price {}",ticker, quantity, stockPrice.getLtp());
                if (quantity.compareTo(BigDecimal.ZERO) > 0) {
                    buyStrategyTrades.add(
                        StrategyTrade.builder()
                            .ticker(ticker)
                            .quantity(quantity)
                            .averagePrice(stockPrice.getLtp())
                            .executionDate(executionPriceDate)
                            .strategyRunnerId(strategyRunner.getId())
                            .tradeType("Buy")
                            .build()
                        );
                    newStrategyPortfolios.add(
                        StrategyPortfolio.builder()
                            .ticker(ticker)
                            .quantity(quantity)
                            .averagePrice(stockPrice.getLtp())
                            .rebalanceDate(stockPrice.getPriceDate())
                            .executionDate(stockPrice.getPriceDate())
                            .strategyRunnerId(strategyRunner.getId())
                            .build()
                    );
                    BigDecimal cost = quantity.multiply(stockPrice.getLtp());
                    availableValue = availableValue.subtract(cost);
                }
            }
        }

        BigDecimal buyTradeValue = buyStrategyTrades.stream()
            .map(trade -> trade.getAveragePrice().multiply(trade.getQuantity()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);

            StrategyPortfolioBalance strategyPortfolioBalance = StrategyPortfolioBalance.builder()
            .strategyRunnerId(strategyRunner.getId())
            .rebalanceDate(executionPriceDate)
            .balance(availableValue)
            .sellValue(sellTradeValue)
            .buyValue(buyTradeValue)
            .incomingTickers(String.join(", ", newPortfolioTickers))
            .outgoingTickers(String.join(", ", exitingTickers))
            .build();
        log.info("available balance = {}", availableValue);

        List<StrategyPortfolio> retainingStrategyPortfolios = currentStrategyPortfolioList.stream()
            .filter(sp -> !exitingTickers.contains(sp.getTicker()))
            .map(sp -> {
                StrategyPortfolio strategyPortfolio = StrategyPortfolio.builder()
                .ticker(sp.getTicker())
                .quantity(sp.getQuantity())
                .averagePrice(sp.getAveragePrice())
                .rebalanceDate(executionPriceDate)
                .executionDate(sp.getExecutionDate())
                .strategyRunnerId(strategyRunner.getId())
                .build();
                return strategyPortfolio;
            }).collect(Collectors.toCollection(ArrayList::new));

        strategyTradeList.clear();
        strategyPortfolioList.clear();

        strategyTradeList.addAll(sellStrategyTrades);
        strategyTradeList.addAll(buyStrategyTrades);
        strategyPortfolioList.addAll(newStrategyPortfolios);
        strategyPortfolioList.addAll(retainingStrategyPortfolios);
        strategyPortfolioBalanceList.add(strategyPortfolioBalance);
        strategyRunner.setLastCalibrationDate(executionPriceDate);

    }

}
