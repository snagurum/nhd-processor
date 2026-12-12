package com.nhd.processor.re.services;

import com.nhd.processor.dto.RuleDTO;
import com.nhd.processor.dto.RuleItemDTO;
import com.nhd.processor.models.StockPrice;
import com.nhd.processor.models.StockStats;
import com.nhd.processor.models.StrategyPortfolio;
import com.nhd.processor.models.StrategyRunner;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleFunctionsTest {

    @Test
    void topByRanksAllRecordsWithoutChangingTheInput() {
        List<StockStats> rows = new ArrayList<>();
        for (int i = 0; i < 2500; i++) {
            rows.add(StockStats.builder().return1yr(BigDecimal.valueOf(i)).build());
        }
        rows.add(null);
        rows.add(new StockStats());
        List<StockStats> original = new ArrayList<>(rows);

        List<StockStats> result = RuleFunctions.topBy(rows, "return1yr", 10);

        assertEquals(10, result.size());
        for (int i = 0; i < result.size(); i++) {
            assertSame(rows.get(2499 - i), result.get(i));
        }
        assertEquals(original, rows);
    }

    @Test
    void topByPreservesPrecisionAndHandlesFewerMatchesAndNonpositiveLimits() {
        StockStats lower = StockStats.builder().return1yr(new BigDecimal("1.000000000000000001")).build();
        StockStats higher = StockStats.builder().return1yr(new BigDecimal("1.000000000000000002")).build();
        StockStats negative = StockStats.builder().return1yr(new BigDecimal("-2")).build();
        List<StockStats> rows = Arrays.asList(lower, null, new StockStats(), negative, higher);

        assertEquals(List.of(higher, lower, negative), RuleFunctions.topBy(rows, "return1yr", 10));
        assertTrue(RuleFunctions.topBy(rows, "return1yr", 0).isEmpty());
        assertTrue(RuleFunctions.topBy(rows, "return1yr", -1).isEmpty());
    }

    @Test
    void mapByKeepsDateKeysAndUsesTheLastRecordForDuplicateKeys() {
        LocalDate date = LocalDate.of(2026, 11, 18);
        StockPrice first = new StockPrice();
        first.setPriceDate(date);
        StockPrice last = new StockPrice();
        last.setPriceDate(date);

        Map<Object, StockPrice> result = RuleFunctions.mapBy(
                Arrays.asList(first, null, new StockPrice(), last), "priceDate");

        assertEquals(1, result.size());
        assertSame(last, result.get(date));
    }

    @Test
    void parseDateUsesEnglishMonthNamesAndHandlesNullAndInvalidInput() {
        assertEquals(LocalDate.of(2026, 11, 18), RuleFunctions.parseDate_ddMonyyyy("18-Nov-2026"));
        assertNull(RuleFunctions.parseDate_ddMonyyyy(null));
        assertThrows(DateTimeParseException.class, () -> RuleFunctions.parseDate_ddMonyyyy("invalid"));
    }

    @Test
    void filterSupportsAllNumericOperatorsAndStringEquality() {
        var low = StockStats.builder().return1yr(new BigDecimal("6.49")).build();
        var equal = StockStats.builder().return1yr(new BigDecimal("6.50")).build();
        var high = StockStats.builder().return1yr(new BigDecimal("6.51")).build();
        var rows = Arrays.asList(high, null, low, equal, new StockStats());
        BigDecimal threshold = new BigDecimal("6.5");

        assertEquals(List.of(equal), RuleFunctions.filter(rows, "return1yr", "==", threshold));
        assertEquals(List.of(high, low), RuleFunctions.filter(rows, "return1yr", "!=", threshold));
        assertEquals(List.of(low), RuleFunctions.filter(rows, "return1yr", "<", threshold));
        assertEquals(List.of(high), RuleFunctions.filter(rows, "return1yr", ">", threshold));
        assertEquals(List.of(low, equal), RuleFunctions.filter(rows, "return1yr", "<=", threshold));
        assertEquals(List.of(high, equal), RuleFunctions.filter(rows, "return1yr", ">=", threshold));

        var tcs = new StockPrice();
        tcs.setTicker("TCS");
        var infy = new StockPrice();
        infy.setTicker("INFY");
        var prices = List.of(tcs, infy);
        assertEquals(List.of(tcs), RuleFunctions.filter(prices, "ticker", "Equals", "TCS"));
        assertEquals(List.of(infy), RuleFunctions.filter(prices, "ticker", "NotEquals", "TCS"));
        assertThrows(IllegalArgumentException.class, () -> RuleFunctions.filter(prices, "ticker", ">", "TCS"));
    }

    @Test
    void ruleEngineRegistersAllFunctionsForConditionsAndActions() {
        StockStats first = StockStats.builder().ticker("HELD").return1yr(BigDecimal.ONE).build();
        StockStats best = StockStats.builder().ticker("NEW").return1yr(BigDecimal.TEN)
            .priceDate(LocalDate.of(2026, 11, 18)).dma50(BigDecimal.TEN).build();
        var held = StrategyPortfolio.builder().id(12L).ticker("HELD").build();
        var stale = StrategyPortfolio.builder().ticker("STALE").build();
        StockPrice price = new StockPrice();
        price.setPriceDate(LocalDate.of(2026, 11, 18));
        price.setLtp(new BigDecimal("10.25"));
        price.setTicker("NEW");
        Map<String, Object> context = new HashMap<>();
        context.put("stockStatsList", List.of(first, best));
        context.put("strategyPortfolioList", List.of(held, stale));
        context.put("stockPriceList", List.of(price));
        context.put("strategyRunner", StrategyRunner.builder().id(7L).build());
        RuleItemDTO item = new RuleItemDTO();
        item.setCondition("parseDate_ddMonyyyy('18-Nov-2026') != null");
        item.setThenValue("""
                leaders = topBy(stockStatsList, 'return1yr', 1);
                diff = difference(stockStatsList, strategyPortfolioList, 'ticker');
                common = intersection(stockStatsList, strategyPortfolioList, 'ticker');
                combined = union(['A', 'B', 'A'], ['B', 'C']);
                exclusive = symetricDifference(['A', 'B'], ['B', 'C']);
                descending = sort(stockStatsList, 'return1yr');
                ascending = sort(stockStatsList, 'return1yr', 'asc');
                filtered = filter(stockStatsList, 'return1yr', 'GreaterThan', 6.5);
                pricesByDate = mapBy(stockPriceList, 'priceDate');
                price = pricesByDate.get(parseDate_ddMonyyyy('18-Nov-2026'));
                matching = filterByMatchingField(stockStatsList, stockPriceList, 'dma50', 'lesserThan', 'ltp');
                custom = filterByMatchingFields(stockStatsList, stockPriceList, ['ticker'], 'dma50', '<', 'ltp');
                logInfo('Selected {} at {}', [price.ticker, price.ltp]);
                parsedDecimal = toBigDecimal(' 6.5 ');
                parsedLong = toLong(' 42 ');
                logWarn('Runner {}', [strategyRunner.id]);
                logTrace('Finished', []);
                """);
        RuleDTO rule = new RuleDTO();
        rule.setRuleItems(List.of(item));
        RuleEngineService engine = new RuleEngineService();

        engine.executeRule(context, rule);
        engine.executeRule(context, rule);

        assertEquals(List.of(best), context.get("leaders"));
        assertEquals(List.of(best), context.get("diff"));
        assertEquals(List.of(first), context.get("common"));
        assertEquals(List.of("A", "B", "C"), context.get("combined"));
        assertEquals(List.of("A", "C"), context.get("exclusive"));
        assertEquals(List.of(best, first), context.get("descending"));
        assertEquals(List.of(first, best), context.get("ascending"));
        assertEquals(List.of(best), context.get("filtered"));
        assertEquals(List.of(best), context.get("matching"));
        assertEquals(List.of(best), context.get("custom"));
        assertThrows(IllegalArgumentException.class, () -> RuleFunctions.filterByMatchingField(
            List.of(best), List.of(price, price), "dma50", "<", "ltp"));
        price.setPriceDate(price.getPriceDate().plusDays(1));
        assertTrue(RuleFunctions.filterByMatchingField(List.of(best), List.of(price), "dma50", "<", "ltp").isEmpty());
        price.setPriceDate(best.getPriceDate());
        assertEquals(List.of(best), RuleFunctions.findNewStockStats(List.of(first, best), List.of(held, stale)));
        assertEquals(List.of(stale), RuleFunctions.findPortfoliosToRedeem(List.of(held, stale), List.of(first, best)));
        assertEquals(new BigDecimal("6.5"), context.get("parsedDecimal"));
        assertEquals(42L, context.get("parsedLong"));
        assertNull(RuleFunctions.toBigDecimal(" "));
        assertNull(RuleFunctions.toLong(" "));
        assertSame(price, context.get("price"));
        assertEquals(StrategyPortfolio.builder().ticker("NEW").quantity(new BigDecimal("2"))
            .averagePrice(price.getLtp()).executionDate(price.getPriceDate())
            .strategyRunnerId(7L).build(), RuleFunctions.createStrategyPortfolio(price, 2,
                (StrategyRunner) context.get("strategyRunner"), null));
        var updated = RuleFunctions.createStrategyPortfolio(price, 3, (StrategyRunner) context.get("strategyRunner"), held);
        assertNotSame(held, updated);
        assertNull(held.getQuantity());
        assertEquals(StrategyPortfolio.builder().ticker("HELD").strategyRunnerId(7L).build(), updated);
    }
}
