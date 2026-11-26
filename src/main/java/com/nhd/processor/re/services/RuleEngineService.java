package com.nhd.processor.re.services;

import com.nhd.processor.dto.RuleDTO;
import com.nhd.processor.dto.RuleItemDTO;
import com.nhd.processor.models.StockPrice;
import com.nhd.processor.models.StrategyPortfolio;
import com.nhd.processor.models.StrategyRunner;
import com.nhd.processor.models.StrategyTrade;

import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

import org.mvel2.MVEL;
import org.mvel2.ParserConfiguration;
import org.mvel2.ParserContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
@Slf4j
public class RuleEngineService {
    private static final Logger log = LoggerFactory.getLogger(RuleEngineService.class);

    private final Map<String, Serializable> expressionCache = new ConcurrentHashMap<>();
    private final ParserConfiguration parserConfig = createParserConfiguration();

    private static ParserConfiguration createParserConfiguration() {
        ParserConfiguration configuration = new ParserConfiguration();
        configuration.setClassLoader(RuleEngineService.class.getClassLoader());
        try {
            // configuration.addImport("findNewStockStats",
            //         RuleFunctions.class.getMethod("findNewStockStats", List.class, List.class));
            // configuration.addImport("findPortfoliosToRedeem",
            //         RuleFunctions.class.getMethod("findPortfoliosToRedeem", List.class, List.class));
            // configuration.addImport("createStrategyPortfolio", RuleFunctions.class.getMethod("createStrategyPortfolio",
            //         StockPrice.class, Number.class,  StrategyRunner.class, StrategyPortfolio.class));
            configuration.addImport("topBy",
                    RuleFunctions.class.getMethod("topBy", List.class, String.class, int.class));
            configuration.addImport("subtractList",
                    RuleFunctions.class.getMethod("subtractList", List.class, List.class));
            configuration.addImport("mapBy",
                    RuleFunctions.class.getMethod("mapBy", List.class, String.class));
            configuration.addImport("filter",
                    RuleFunctions.class.getMethod("filter", List.class, String.class, String.class, Object.class));
            configuration.addImport("filterByField",
                    RuleFunctions.class.getMethod("filterByField", List.class, String.class, String.class, String.class));
            configuration.addImport("extractField",
                    RuleFunctions.class.getMethod("extractField", List.class, String.class));
            configuration.addImport("logInfo", RuleFunctions.class.getMethod("logInfo", String.class, List.class));
            configuration.addImport("logWarn", RuleFunctions.class.getMethod("logWarn", String.class, List.class));
            configuration.addImport("logTrace", RuleFunctions.class.getMethod("logTrace", String.class, List.class));
            configuration.addImport("parseDate_ddMonyyyy",
                    RuleFunctions.class.getMethod("parseDate_ddMonyyyy", String.class));
            configuration.addImport("StrategyPortfolio", StrategyPortfolio.class);
            configuration.addImport("StrategyTrade", StrategyTrade.class);
            configuration.addImport("rebalanceStrategyPortfolios",
                    RuleFunctions.class.getMethod("rebalanceStrategyPortfolios",
                        List.class,
                        List.class,
                        List.class,
                        List.class,
                        List.class,
                        StrategyRunner.class,
                        List.class,
                        List.class,
                        List.class,
                        List.class,
                        LocalDate.class));
            configuration.addImport("rebalanceStrategyPortfoliosAllOps",
                    RuleFunctions.class.getMethod("rebalanceStrategyPortfoliosAllOps",
                        List.class,
                        List.class,
                        List.class,
                        List.class,
                        List.class,
                        StrategyRunner.class,
                        LocalDate.class));
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("Unable to register rule functions", e);
        }
        return configuration;
    }

    public void executeRule(Map<String, Object> context, RuleDTO rule) {
        if (rule == null || rule.getRuleItems() == null) {
            return;
        }

        try {
            for (RuleItemDTO item : rule.getRuleItems()) {
                String conditionStr = item.getCondition();
                Serializable compiledCondition = getCompiledExpression(conditionStr);
                Boolean isMatched = MVEL.executeExpression(compiledCondition, context, Boolean.class);
                if (Boolean.TRUE.equals(isMatched)) {
                    executeAction(item.getThenValue(), context);
                } else if (item.getElseValue() != null) {
                    executeAction(item.getElseValue(), context);
                }
            }
        } catch (Exception e) {
            log.error("Error... context = {}", context.get("stockPriceList"), e);
            throw e;
        }
    }

    private void executeAction(String actionExpression, Map<String, Object> context) {
        if (actionExpression != null && !actionExpression.trim().isEmpty()) {
            Serializable compiledAction = getCompiledExpression(actionExpression);
            MVEL.executeExpression(compiledAction, context);
        }
    }

    private Serializable getCompiledExpression(String expression) {
        return expressionCache.computeIfAbsent(expression, expr -> {
            ParserContext parserContext = new ParserContext(parserConfig);
            return MVEL.compileExpression(expr, parserContext);
        });
    }
}
