package com.nhd.processor.re.services;

import com.nhd.processor.dto.RuleDTO;
import com.nhd.processor.dto.RuleItemDTO;
import com.nhd.processor.models.StockPrice;
import com.nhd.processor.models.StockStats;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class SSLDMARuleTest {

    @Test
    void seedsRsiFromSevenAndFourteenChangesAndAppliesWilderSmoothing() throws IOException {
        double[] values = {100, 102, 101, 103, 102, 104, 103, 105, 104, 106, 105, 107, 106, 108, 107, 109};
        List<StockStats> stats = evaluate(values);

        assertNull(stats.get(6).getRsi7());
        assertNotNull(stats.get(7).getRsi7());
        assertEquals(100.0 * 8 / 11, stats.get(7).getRsi7().doubleValue(), 0.000001);
        assertEquals(100.0 * 48 / 73, stats.get(8).getRsi7().doubleValue(), 0.000001);
        assertNull(stats.get(13).getRsi14());
        assertNotNull(stats.get(14).getRsi14());
        assertEquals(100.0 * 14 / 21, stats.get(14).getRsi14().doubleValue(), 0.000001);
        assertEquals(100.0 * 15 / 21.5, stats.get(15).getRsi14().doubleValue(), 0.000001);
    }

    @Test
    void handlesRisingFallingAndFlatPrices() throws IOException {
        for (int direction : new int[] {1, -1, 0}) {
            double[] values = new double[30];
            for (int i = 0; i < values.length; i++) {
                values[i] = 100 + direction * i;
            }
            List<StockStats> stats = evaluate(values);
            double expected = direction > 0 ? 100 : direction < 0 ? 0 : 50;
            for (int i = 0; i < stats.size(); i++) {
                if (i < 7) {
                    assertNull(stats.get(i).getRsi7());
                } else {
                    assertNotNull(stats.get(i).getRsi7());
                    assertEquals(expected, stats.get(i).getRsi7().doubleValue(), 0.000001);
                }
                if (i < 14) {
                    assertNull(stats.get(i).getRsi14());
                } else {
                    assertNotNull(stats.get(i).getRsi14());
                    assertEquals(expected, stats.get(i).getRsi14().doubleValue(), 0.000001);
                }
            }
        }
    }

    @Test
    void calculatesDropAndUsesDmaOutputsForReturnToVolatility() throws IOException {
        double[] values = new double[366];
        for (int i = 0; i < values.length; i++) {
            values[i] = 100 + i;
        }
        List<StockStats> stats = evaluate(values);

        assertNull(stats.get(0).getR2v1yr());
        assertNull(stats.get(0).getR2v6m());
        assertNull(stats.get(0).getR2v3m());
        assertNull(stats.get(0).getR2v1m());
        StockStats last = stats.get(365);
        assertEquals(7.0, last.getDropPercentage().doubleValue(), 0.000001);
        assertEquals(last.getReturn1yr().doubleValue() / last.getStdDev1yr().doubleValue(),
            last.getR2v1yr().doubleValue(), 0.000001);
        assertEquals(last.getReturn6m().doubleValue() / last.getStdDev6m().doubleValue(),
            last.getR2v6m().doubleValue(), 0.000001);
        assertEquals(last.getReturn3m().doubleValue() / last.getStdDev3m().doubleValue(),
            last.getR2v3m().doubleValue(), 0.000001);
        assertEquals(last.getReturn1m().doubleValue() / last.getStdDev1m().doubleValue(),
            last.getR2v1m().doubleValue(), 0.000001);
    }

    private RuleItemDTO ruleItem(String resource) throws IOException {
        RuleItemDTO item = new RuleItemDTO();
        item.setCondition("1 == 1");
        try (var input = getClass().getResourceAsStream(resource)) {
            assertNotNull(input);
            item.setThenValue(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        return item;
    }

    private List<StockStats> evaluate(double[] values) throws IOException {
        List<StockPrice> prices = new ArrayList<>();
        List<StockStats> stats = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            StockPrice price = new StockPrice();
            price.setTicker("TEST");
            price.setPriceDate(LocalDate.of(2026, 1, 1).plusDays(i));
            price.setLtp(BigDecimal.valueOf(values[i]));
            price.setHigh52(BigDecimal.valueOf(500));
            prices.add(price);
            stats.add(new StockStats());
        }
        RuleDTO rule = new RuleDTO();
        rule.setRuleItems(List.of(ruleItem("/rules/SSL-DMA.rule"), ruleItem("/rules/SSL-RSI.rule")));
        Map<String, Object> context = new HashMap<>();
        context.put("stockPriceList", prices);
        context.put("stockStatsList", stats);
        new RuleEngineService().executeRule(context, rule);
        return stats;
    }
}
