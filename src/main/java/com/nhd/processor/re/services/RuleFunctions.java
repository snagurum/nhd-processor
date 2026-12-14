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
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;

@UtilityClass
public class RuleFunctions {
    private static final Logger log = LoggerFactory.getLogger(RuleFunctions.class);

    public static final DateTimeFormatter DF_DDMMMYYYY =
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

    public static <T> List<T> sort(List<T> items, String field, String... order) {
        if (order.length > 1) {
            throw new IllegalArgumentException("Specify at most one sort order");
        }
        String direction = order.length == 0 ? "desc" : order[0].trim().toLowerCase(Locale.ROOT);
        Comparator<Object> values = switch (direction) {
            case "asc" -> RuleFunctions::compareSortValues;
            case "desc" -> (left, right) -> compareSortValues(right, left);
            default -> throw new IllegalArgumentException("Sort order must be asc or desc");
        };
        List<T> result = new ArrayList<>(items);
        result.sort(Comparator.comparing(item -> item == null ? null : MVEL.getProperty(field, item),
            Comparator.nullsLast(values)));
        return result;
    }

    @SuppressWarnings("unchecked")
    private static int compareSortValues(Object left, Object right) {
        if (left instanceof Number leftNumber && right instanceof Number rightNumber) {
            return new BigDecimal(leftNumber.toString()).compareTo(new BigDecimal(rightNumber.toString()));
        }
        if (left instanceof Comparable<?> comparable && left.getClass().isInstance(right)) {
            return ((Comparable<Object>) comparable).compareTo(right);
        }
        throw new IllegalArgumentException("Sort field values must be comparable");
    }

    public static <T> List<T> difference(List<T> listA, List<? extends T> listB, String... field) {
        return combineLists(listA, listB, SetOperation.DIFFERENCE, field);
    }

    public static <T> List<T> intersection(List<T> listA, List<? extends T> listB, String... field) {
        return combineLists(listA, listB, SetOperation.INTERSECTION, field);
    }

    public static <T> List<T> union(List<T> listA, List<? extends T> listB, String... field) {
        return combineLists(listA, listB, SetOperation.UNION, field);
    }

    public static <T> List<T> symetricDifference(List<T> listA, List<? extends T> listB, String... field) {
        return combineLists(listA, listB, SetOperation.SYMMETRIC_DIFFERENCE, field);
    }

    private enum SetOperation { DIFFERENCE, INTERSECTION, UNION, SYMMETRIC_DIFFERENCE }

    private static <T> List<T> combineLists(List<T> listA, List<? extends T> listB, SetOperation operation,
            String... field) {
        if (field.length > 1 || (field.length == 1 && (field[0] == null || field[0].isBlank()))) {
            throw new IllegalArgumentException("Specify at most one nonblank match field");
        }
        String property = field.length == 0 ? null : field[0];
        Map<Object, T> left = indexSetItems(listA, property);
        Map<Object, T> right = indexSetItems(listB, property);
        switch (operation) {
            case DIFFERENCE -> left.keySet().removeAll(right.keySet());
            case INTERSECTION -> left.keySet().retainAll(right.keySet());
            case UNION -> right.forEach((key, item) -> {
                if (!left.containsKey(key)) {
                    left.put(key, item);
                }
            });
            case SYMMETRIC_DIFFERENCE -> right.forEach((key, item) -> {
                if (left.containsKey(key)) {
                    left.remove(key);
                } else {
                    left.put(key, item);
                }
            });
        }
        return new ArrayList<>(left.values());
    }

    private static <T> Map<Object, T> indexSetItems(List<? extends T> items, String property) {
        Map<Object, T> result = new LinkedHashMap<>();
        for (T item : items) {
            Object key = property == null || item == null ? item : MVEL.getProperty(property, item);
            if (!result.containsKey(key)) {
                result.put(key, item);
            }
        }
        return result;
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
        var matches = fieldMatcher(operator);
        List<T> result = new ArrayList<>();
        for (T item : items) {
            if (item != null && matches.test(MVEL.getProperty(field, item), MVEL.getProperty(compareField, item))) {
                result.add(item);
            }
        }
        return result;
    }

    public static List<StockStats> filterByMatchingField(List<StockStats> stockStats, List<StockPrice> stockPrices,
            String field, String operator, String compareField) {
        return filterByMatchingFields(stockStats, stockPrices, List.of("ticker", "priceDate"), field, operator, compareField);
    }

    public static <T> List<T> filterByMatchingFields(List<T> items, List<?> comparisonItems, List<String> matchFields,
            String field, String operator, String compareField) {
        if (matchFields == null || matchFields.isEmpty()) {
            throw new IllegalArgumentException("At least one match field is required");
        }
        var matches = fieldMatcher(operator);
        Map<List<Object>, Object> comparisonByKey = new LinkedHashMap<>();
        for (Object item : comparisonItems) {
            List<Object> key = matchingKey(item, matchFields);
            if (key != null && comparisonByKey.putIfAbsent(key, item) != null) {
                throw new IllegalArgumentException("Duplicate comparison row for match key: " + key);
            }
        }
        List<T> result = new ArrayList<>();
        for (T item : items) {
            Object comparison = comparisonByKey.get(matchingKey(item, matchFields));
            if (comparison != null && matches.test(MVEL.getProperty(field, item),
                    MVEL.getProperty(compareField, comparison))) {
                result.add(item);
            }
        }
        return result;
    }

    private static List<Object> matchingKey(Object item, List<String> fields) {
        if (item == null) {
            return null;
        }
        List<Object> key = new ArrayList<>(fields.size());
        for (String field : fields) {
            Object value = MVEL.getProperty(field, item);
            if (value == null) {
                return null;
            }
            key.add(value);
        }
        return key;
    }

    private static BiPredicate<Object, Object> fieldMatcher(String operator) {
        String operation = switch (operator.trim().toLowerCase(Locale.ROOT)) {
            case "==", "equals" -> "==";
            case "!=", "notequals" -> "!=";
            case "<", "lessthan", "lesserthan" -> "<";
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

        return (leftValue, rightValue) -> {
            if (leftValue instanceof Number leftNum && rightValue instanceof Number rightNum) {
                BigDecimal leftDecimal = new BigDecimal(leftNum.toString());
                BigDecimal rightDecimal = new BigDecimal(rightNum.toString());
                return matches.test(leftDecimal.compareTo(rightDecimal));
            } else if (leftValue instanceof String leftStr && rightValue instanceof String rightStr) {
                if (!operation.equals("==") && !operation.equals("!=")) {
                    throw new IllegalArgumentException("String filters support only Equals and NotEquals");
                }
                return matches.test(leftStr.compareTo(rightStr));
            }
            return false;
        };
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

    public static BigDecimal toBigDecimal(String value){
        return value == null || value.isBlank() ? null : new BigDecimal(value.trim());
    }

    public static Long toLong(String value){
        return value == null || value.isBlank() ? null : Long.valueOf(value.trim());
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
            .distinct()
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
            .filter(portfolio -> stockPricesMap.containsKey(portfolio.getTicker()))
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

        Set<String> soldTickers = sellStrategyTrades.stream().map(StrategyTrade::getTicker).collect(Collectors.toSet());
        List<StrategyPortfolio> retainingStrategyPortfolios = currentStrategyPortfolioList.stream()
            .filter(sp -> !soldTickers.contains(sp.getTicker()))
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
        strategyPortfolioBalance.setPortfolioValue(StrategyPortfoliosService.portfolioValue(
            strategyPortfolioList, stockPriceList, executionPriceDate));
        strategyPortfolioBalanceList.add(strategyPortfolioBalance);
        strategyRunner.setLastCalibrationDate(executionPriceDate);

    }

    public static void rebalanceStrategyPortfolios(
            List<StockStats> newStockStatsList,
            List<StockPrice> stockPriceList,
            List<StrategyPortfolio> strategyPortfolioList,
            List<StrategyTrade> strategyTradeList,
            List<StrategyPortfolioBalance> strategyPortfolioBalanceList,
            StrategyRunner strategyRunner,
            List<String> currentPortfolioTickers,
            List<String> incomingTickers,
            List<String> newPortfolioTickers,
            List<String> exitingTickers,
            LocalDate rebalanceDate) {
        Map<String, StockPrice> stockPricesMap = StrategyPortfoliosService.indexExecutionPrices(stockPriceList, rebalanceDate);
        List<StrategyPortfolio> currentPortfolio = StrategyPortfoliosService.loadCurrentPortfolio(strategyPortfolioList, strategyRunner);
        BigDecimal previousBalance = StrategyPortfoliosService.findPreviousBalance(strategyPortfolioBalanceList, strategyRunner);
        StrategyPortfoliosService.Sales sales = StrategyPortfoliosService.planSales(currentPortfolio, exitingTickers, stockPricesMap, strategyRunner, rebalanceDate);
        BigDecimal sellValue = StrategyPortfoliosService.tradeValue(sales.trades());
        log.info("Rebalance date = {}", rebalanceDate);
        log.info("Previous cash balance = {}", previousBalance);
        log.info("Sell value = {}", sellValue);
        log.info("Pending sells = {}", sales.pendingTickers());

        List<String> eligibleTickers = StrategyPortfoliosService.findEligibleBuys(newPortfolioTickers, currentPortfolio, stockPricesMap);
        StrategyPortfoliosService.Purchases purchases = StrategyPortfoliosService.allocatePurchases(eligibleTickers, stockPricesMap, previousBalance.add(sellValue),
            strategyRunner, rebalanceDate);
        BigDecimal buyValue = StrategyPortfoliosService.tradeValue(purchases.trades());
        List<StrategyPortfolio> retained = StrategyPortfoliosService.retainUnsoldHoldings(currentPortfolio, sales.trades(),
            strategyRunner, rebalanceDate);
        StrategyPortfolioBalance balance = StrategyPortfoliosService.recordBalance(strategyRunner, rebalanceDate, purchases.remainingCash(),
            sellValue, buyValue, purchases.trades(), sales.trades());

        strategyTradeList.clear();
        strategyPortfolioList.clear();
        strategyTradeList.addAll(sales.trades());
        strategyTradeList.addAll(purchases.trades());
        strategyPortfolioList.addAll(purchases.portfolios());
        strategyPortfolioList.addAll(retained);
        balance.setPortfolioValue(StrategyPortfoliosService.portfolioValue(
            strategyPortfolioList, stockPriceList, rebalanceDate));
        strategyPortfolioBalanceList.add(balance);
        strategyRunner.setLastCalibrationDate(rebalanceDate);

        log.info("Executed buys = {}", StrategyPortfoliosService.tradeTickers(purchases.trades()));
        log.info("Executed sells = {}", StrategyPortfoliosService.tradeTickers(sales.trades()));
        log.info("Pending sells = {}", sales.pendingTickers());
        log.info("Final cash balance = {}", purchases.remainingCash());
        log.info("Sell value = {}, Buy value = {}", sellValue, buyValue);
    }

}
