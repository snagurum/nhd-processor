package com.nhd.processor.jobs.services;

import com.nhd.processor.dto.RuleDTO;
import com.nhd.processor.dto.RuleItemDTO;
import com.nhd.processor.models.Ca;
import com.nhd.processor.models.LoadCa;
import com.nhd.processor.re.services.RuleEngineService;
import com.nhd.processor.services.CorporateActionService;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CorporateActionRuleTest {
    @Test
    @SuppressWarnings("unchecked")
    void runsLocalRuleWithMultipleActionsForOneSymbol() throws IOException {
        Path ruleFile = Path.of("src/main/resources/rules/CA.rule");
        assumeTrue(Files.isRegularFile(ruleFile), "Private CA rule is unavailable");
        var item = new RuleItemDTO();
        item.setCondition("1 == 1");
        item.setThenValue(Files.readString(ruleFile));
        var rule = new RuleDTO();
        rule.setSourceTables("LOAD_CA");
        rule.setDestinationTable("CA");
        rule.setRuleItems(List.of(item));
        var date = LocalDate.of(2025, 8, 25);
        var rows = List.of("Bonus 1:2 / Face Value Split (Sub-Division) - From Rs 10/- Per Share To Re 1/- Per Share",
            "Bon 3:2/Fv Spl Rs.5tors.2", "Bonus NCRPS 4:1", "Bonus Debentures 1:1",
            "Bonus 1 Dvr : 10 Eq Share", "Div Fin-Rs.22 + Spl-Rs.18", "Bonus Preference Shares 21:1")
            .stream().map(purpose -> {
                var row = new LoadCa();
                row.setSymbol("ABC");
                row.setPurpose(purpose);
                row.setExDate(date);
                return row;
            }).toList();
        var service = mock(CorporateActionService.class);
        when(service.loadFrom(date, null)).thenReturn(rows);
        var loader = new RuleEngineDataLoader("", null, null, null, null, null, null, null, null, service);
        Map<String, Object> context = new HashMap<>();
        loader.loadSourceTableDataForFromDate(context, rule, date, null, "ALL");
        loader.loadDestTable(context, rule, "ALL");
        new RuleEngineService().executeRule(context, rule);
        var result = (List<Ca>) context.get("caList");
        assertEquals(rows.size(), result.size());
        assertEquals("1:2", result.get(0).getBonus());
        assertEquals("10:1", result.get(0).getSplit());
        assertEquals("3:2", result.get(1).getBonus());
        assertEquals("5:2", result.get(1).getSplit());
        for (int i = 2; i < rows.size(); i++) {
            assertEquals(rows.get(i).getPurpose(), result.get(i).getPurpose());
            assertEquals(date, result.get(i).getExDate());
            assertNull(result.get(i).getBonus());
            assertNull(result.get(i).getSplit());
        }
    }
}
