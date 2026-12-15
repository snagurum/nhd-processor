package com.nhd.processor.jobs.services;

import com.nhd.processor.config.ProcessorProperties;
import com.nhd.processor.dto.RuleDTO;
import com.nhd.processor.models.JobRunner;
import com.nhd.processor.models.StrategyRunner;
import com.nhd.processor.models.TickerList;
import com.nhd.processor.re.services.RuleEngineService;
import com.nhd.processor.services.RuleService;
import com.nhd.processor.services.StockService;
import com.nhd.processor.services.StrategyService;
import com.nhd.processor.services.TickerListService;

import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableSet;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ETLEngineService {

    private final RuleService ruleService;
    private final RuleEngineService ruleEngineService;
    private final RuleEngineDataLoader ruleEngineDataLoaderService;
    private final DbPersistenceService dbPersistenceService;
    private final StockService stockService;
    private final StrategyService strategyService;
    private final ProcessorProperties properties;
    private final TickerListService tickerListService;

    public void executeJobRunner(JobRunner jobRunner, LocalDate fromDate){
        executeJobRunner(jobRunner, null, fromDate);
    }

    public void executeJobRunner(JobRunner jobRunner, List<String> requestedTickers, LocalDate fromDate){
        log.info("Running JobRunner {}",jobRunner);
        String tickerListName = jobRunner.getTickerListName();
        List<String> tickers = normalizeTickers(requestedTickers);
        boolean useConfiguredTickers = tickers.isEmpty();
        if (useConfiguredTickers) {
            TickerList tickerList = tickerListService.getTickerList(tickerListName)
                .orElseThrow(() -> new IllegalArgumentException("TickerList not found with name: " + tickerListName));
            tickers = List.of(tickerList.getTickerList().split(","));
        }
        List<String> ruleNames = List.of(jobRunner.getRules().split(","));

        for (String ruleName : ruleNames) {
            RuleDTO rule = ruleService.getRuleByName(ruleName);
            log.info("rule details  = {}", rule);
            LocalDate startDate = getStartDate(rule, fromDate);
            if("FROM_DATE".equals(rule.getAlgoType())){
                if(useConfiguredTickers && "ALL".equals(tickerListName))
                    executeRuleForFromDate(rule, startDate, null, tickerListName);
                else executeRuleForFromDate(rule, startDate, tickers, tickerListName);
            }else{
                executeRuleForTickersInParallel(rule, tickers, fromDate, tickerListName);
            }
        }
    }

    public void executeStrategyRunner(StrategyRunner strategyRunner) {
        String period = Objects.toString(strategyRunner.getRebalancePeriod(), "").trim().toUpperCase(Locale.ROOT);
        int maxValue = switch (period) {
            case "MONTHLY" -> 31;
            case "WEEKLY" -> 7;
            default -> throw new IllegalArgumentException("rebalancePeriod must be MONTHLY or WEEKLY");
        };
        Integer value = strategyRunner.getRebalanceValue();
        if (value == null || value < 1 || value > maxValue) {
            throw new IllegalArgumentException("rebalanceValue must be between 1 and " + maxValue + " for " + period);
        }

        String ruleName = strategyRunner.getRuleName().trim();
        RuleDTO rule = ruleService.findRuleByName(ruleName)
            .orElseThrow(() -> new NoSuchElementException("Rule " + ruleName + " not found"));
        LocalDate startDate = getStartDate(rule, strategyRunner.getStartDate());
        LocalDate endDate = strategyRunner.getEndDate();
        if (endDate == null) {
            endDate = LocalDate.now().minusDays(1);
        }
        if (startDate.isAfter(endDate)) {
            return;
        }

        NavigableSet<LocalDate> tradingDates = new TreeSet<>(ruleEngineDataLoaderService.getDistinctTradingDates().keySet());
        boolean monthly = "MONTHLY".equals(period);
        strategyService.deleteStrategyRecords(strategyRunner.getId());
        startDate.datesUntil(endDate.plusDays(1))
            .filter(date -> value == (monthly ? date.getDayOfMonth() : date.getDayOfWeek().getValue() % 7 + 1))
            .map(tradingDates::ceiling)
            .filter(Objects::nonNull)
            .distinct()
            .forEach(date ->{
                log.trace("{}, Executing rule {} for date {}",strategyRunner.getName(),rule.getName(), date);
                DbPersistenceService.PersistenceBuffer buffer = dbPersistenceService.newBuffer();
                executeRuleForFromDate(rule, date, strategyRunner, buffer);
                dbPersistenceService.flushData(buffer, true);
            });
    }

    public void executeRuleForFromDate(RuleDTO rule, LocalDate startDate , List<String> tickers, String tickerListName){
        Map<String, Object> jobContext = new HashMap<>();
        DbPersistenceService.PersistenceBuffer buffer = dbPersistenceService.newBuffer();
        if ("LOAD_CA".equals(rule.getSourceTables())) {
            executeRuleForDate(rule, startDate, tickers, tickerListName, jobContext, buffer);
            dbPersistenceService.flushData(buffer, true);
            return;
        }
        Map<LocalDate, LocalDate> tradingDates = ruleEngineDataLoaderService.getDistinctTradingDates();
        startDate.datesUntil(LocalDate.now())
            .filter(tradingDates::containsKey)
            .forEach(date -> {
                log.trace("running executeRuleForDate for {}",date);
                executeRuleForDate(rule, date, tickers, tickerListName, jobContext, buffer);
            });
        dbPersistenceService.peristData(buffer, true, jobContext, rule.getDestinationTable());
    }

    private void executeRuleForFromDate(RuleDTO rule, LocalDate date, StrategyRunner strategyRunner,
            DbPersistenceService.PersistenceBuffer buffer) {
        Map<String, Object> context = new HashMap<>();
        context.put("strategyRunner", strategyRunner);
        context.put("priceDate", date);
        String tickerListName = strategyRunner.getTickerListName();
        List<String> tickers = null;
        if (tickerListName != null && !tickerListName.isBlank() && !"ALL".equals(tickerListName)) {
            TickerList tickerList = tickerListService.getTickerList(tickerListName, date)
                .orElseThrow(() -> new IllegalArgumentException("TickerList not found with name: " + tickerListName));
            tickers = List.of(tickerList.getTickerList().split(","));
        }

        log.trace("tickerListName = {} , [{}]" , tickerListName, tickers    );
        executeRuleForDate(rule, date, tickers, tickerListName, context, buffer);
    }

    private void executeRuleForDate(RuleDTO rule, LocalDate date, List<String> tickers, String tickerListName,
            Map<String, Object> context, DbPersistenceService.PersistenceBuffer buffer) {
        ruleEngineDataLoaderService.loadSourceTableDataForFromDate(context, rule, date, tickers, tickerListName);
        ruleEngineDataLoaderService.loadDestTable(context, rule, tickerListName);
        ruleEngineService.executeRule(context, rule);
        dbPersistenceService.peristData(buffer, false, context, rule.getDestinationTable());
    }

    public void executeRuleForTickers(RuleDTO rule, List<String> tickers, LocalDate startDate, String tickerListName){
        Map<String, Object> context = new HashMap<>();
        DbPersistenceService.PersistenceBuffer buffer = dbPersistenceService.newBuffer();

        if(tickers.size() == 1 && "***ALL***".equals(tickers.get(0))){
            tickers = stockService.getAllActiveTickers();
        }

        for (String ticker : tickers) {
            ruleEngineDataLoaderService.loadSourceTableDataForTicker(context, rule, ticker, startDate);
            ruleEngineDataLoaderService.loadDestTable(context, rule, tickerListName);
            ruleEngineService.executeRule(context, rule);
            dbPersistenceService.peristData(buffer, false, context, rule.getDestinationTable());
        }
        dbPersistenceService.peristData(buffer, true, context, rule.getDestinationTable());
    }

    public void executeRuleForTickersInParallel(RuleDTO rule, List<String> tickers, LocalDate startDate, String tickerListName) {
        DbPersistenceService.PersistenceBuffer buffer = dbPersistenceService.newBuffer();
        if (tickers.size() == 1 && "***ALL***".equals(tickers.get(0))) {
            tickers = stockService.getAllActiveTickers();
        }
        int chunkSize = properties.getEtlTickerChunkSize();

        for (int i = 0; i < tickers.size(); i += chunkSize) {
            List<String> chunk = tickers.subList(i, Math.min(i + chunkSize, tickers.size()));
            log.info("loading ruleEngine data for tickers[{}..{}]({})...", chunk.get(0),chunk.get(chunk.size()-1),chunk.size());
            List<Map<String,Object>> allContexts = ruleEngineDataLoaderService.loadSourceDestDataForTickers(rule, chunk, startDate);
            log.info("Executing ruleEngine for tickers [{}..{}]({})", chunk.get(0),chunk.get(chunk.size()-1),chunk.size());
            allContexts.parallelStream()
                .forEach(localContext -> {
                    ruleEngineService.executeRule(localContext, rule);
                });
            log.info("persisting data for tickers[{}..{}]({})", chunk.get(0),chunk.get(chunk.size()-1),chunk.size());
            dbPersistenceService.peristData(buffer, true, allContexts, rule.getDestinationTable());
        }
    }

    private LocalDate getStartDate(RuleDTO rule, LocalDate fromDate){
        LocalDate startDate = (null == fromDate) ? properties.getEtlDefaultFromDate() : fromDate;
        if(rule.getType().equals("MOMENTUM"))
            startDate = (null == fromDate) ? properties.getEtlMomentumFromDate() : fromDate;
        return startDate;
    }

    private static List<String> normalizeTickers(List<String> tickers) {
        if (tickers == null) {
            return List.of();
        }
        return tickers.stream()
            .filter(Objects::nonNull)
            .map(String::trim)
            .filter(ticker -> !ticker.isEmpty())
            .collect(Collectors.toList());
    }
}
