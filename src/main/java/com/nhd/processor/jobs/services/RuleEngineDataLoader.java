package com.nhd.processor.jobs.services;

import com.nhd.processor.config.ProcessorProperties;
import com.nhd.processor.dto.BspSearchResponse;
import com.nhd.processor.dto.LoadBspTickerDTO;
import com.nhd.processor.dto.RuleDTO;
import com.nhd.processor.models.MomentumStats;
import com.nhd.processor.models.MomentumZStats;
import com.nhd.processor.models.MomentumZStatsScore;
import com.nhd.processor.models.Ca;
import com.nhd.processor.models.StockPrice;
import com.nhd.processor.models.StockStats;
import com.nhd.processor.models.StrategyPortfolio;
import com.nhd.processor.models.StrategyRunner;
import com.nhd.processor.re.services.RuleFunctions;
import com.nhd.processor.services.CorporateActionService;
import com.nhd.processor.services.MomentumStatsService;
import com.nhd.processor.services.StockPriceService;
import com.nhd.processor.services.StockStatsService;
import com.nhd.processor.services.StrategyService;
import com.nhd.processor.services.StockService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import lombok.extern.slf4j.Slf4j;

import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
public class RuleEngineDataLoader {
    private final CorporateActionService corporateActionService;

    private static DateTimeFormatter DF_DDMMMYYYY = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH);

    private final String loaderUrl;
    private final RestTemplate restTemplate;
    private final StockPriceService stockPriceService;
    private final StockStatsService stockStatsService;
    private final MomentumStatsService momentumStatsService;
    private final StrategyService strategyService;
    private final StockService stockService;
    private final ObjectMapper objectMapper;
    private final ProcessorProperties properties;

    public RuleEngineDataLoader(@Value("${app.loader.url}") String loaderUrl
        , RestTemplate restTemplate
        , StockPriceService stockPriceService
        , StockStatsService stockStatsService
        , MomentumStatsService momentumStatsService
        , StrategyService strategyService
        , StockService stockService
        , ObjectMapper objectMapper
        , ProcessorProperties properties, CorporateActionService corporateActionService){
        this.corporateActionService = corporateActionService;
        this.loaderUrl = loaderUrl;
        this.restTemplate = restTemplate;
        this.stockPriceService = stockPriceService;
        this.stockStatsService = stockStatsService;
        this.momentumStatsService = momentumStatsService;
        this.strategyService = strategyService;
        this.stockService = stockService;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public Map<LocalDate, LocalDate> getDistinctTradingDates(){
        String baseUrl = this.loaderUrl + "/bsp/tradingDates";
        ParameterizedTypeReference<List<LocalDate>> typeRef = new ParameterizedTypeReference<List<LocalDate>>() {};
        ResponseEntity<List<LocalDate>> response = restTemplate.exchange(
            baseUrl,
            HttpMethod.GET,
            null,
            typeRef
        );

        return response.getBody().stream()
            .collect(Collectors.toMap(
                    date -> date,
                    date -> date,
                    (existing, replacement) -> existing
            ));
    }

    @SuppressWarnings("unchecked")
    public void loadSourceTableDataForFromDate(Map<String, Object> context, RuleDTO rule, LocalDate startDate, List<String> tickers, String identifierName) {
        if (rule.getSourceTables() == null) return;
        String[] sourceTables = rule.getSourceTables().split(",");

        for (String sourceTable : sourceTables) {
            switch (sourceTable.trim()) {
                case "LOAD_CA" -> context.put("loadCaList", corporateActionService.loadFrom(startDate, tickers));
                case "LOAD_BSP_TICKER" -> {
                    List<LoadBspTickerDTO> existing = (List<LoadBspTickerDTO>) context.computeIfAbsent("bspList", k -> new ArrayList<>());
                    existing.addAll(getLoaderBsp(startDate, tickers));
                }
                case "df" -> context.put("df", DF_DDMMMYYYY);
                case "STOCK_PRICE" -> {
                    List<StockPrice> existing = (List<StockPrice>) context.computeIfAbsent("stockPriceList", k -> new ArrayList<>());
                    existing.addAll(stockPriceService.getStockPricesFromDate(startDate, tickers));
                }
                case "STOCK_STATS" -> {
                    List<StockStats> existing = (List<StockStats>) context.computeIfAbsent("stockStatsList", k -> new ArrayList<>());
                    existing.addAll(stockStatsService.getStockStatsForDate(startDate, tickers));
                }
                case "MOMENTUM_STATS" -> { // identifierName is tickerListName
                    List<MomentumStats> existingMomentumStats = (List<MomentumStats>) context.computeIfAbsent("momentumStatsList", k -> new ArrayList<>());
                    existingMomentumStats.addAll(getMomentumStatsForDate(startDate,tickers));
                    context.put("tickerListName", identifierName);
                    context.put("priceDate", startDate);
                }
                case "MOMENTUM_Z_STATS" -> { // identifierName is tickerListName
                    context.put("momentumZStats",getMomentumZStatsForDate(startDate, identifierName));
                    context.put("tickerListName", identifierName);
                    context.put("priceDate", startDate);
                }
                case "STRATEGY_PORTFOLIO", "STRATEGY_PORTFOLIO_BALANCE", "STRATEGY_TRADE" -> {
                    String strategyRunnerName = context.get("strategyRunner") instanceof StrategyRunner runner
                        ? runner.getName()
                        : identifierName;
                    if ("STRATEGY_PORTFOLIO".equals(sourceTable.trim())) {
                        context.put("strategyPortfolioList",
                            new ArrayList<>(strategyService.getStrategyPortfolios(strategyRunnerName)));
                    } else if ("STRATEGY_PORTFOLIO".equals(sourceTable.trim())) {
                        context.put("strategyTradesList", strategyService.getStrategyTrades(strategyRunnerName));
                    } else {
                        context.put("strategyPortfolioBalanceList", strategyService.getStrategyPortfolioBalances(strategyRunnerName));
                    }
                    context.put("strategyRunnerName", strategyRunnerName);
                }
                case "TRADING_DATES" ->{
                    log.info("tradingDatesList = {}",getDistinctTradingDates().keySet());
                    context.put("tradingDatesList", getDistinctTradingDates().keySet());
                }
            }
        }
        loadRetainedHoldingPrices(context, startDate);
    }

    @SuppressWarnings("unchecked")
    private void loadRetainedHoldingPrices(Map<String, Object> context, LocalDate date) {
        if (!(context.get("strategyRunner") instanceof StrategyRunner runner)
                || !(context.get("stockPriceList") instanceof List<?>)) {
            return;
        }
        List<StrategyPortfolio> holdings = (List<StrategyPortfolio>) context.get("strategyPortfolioList");
        if (holdings == null || runner.getLastCalibrationDate() == null) {
            return;
        }
        List<StockPrice> prices = (List<StockPrice>) context.get("stockPriceList");
        Set<String> pricedTickers = prices.stream()
            .filter(Objects::nonNull)
            .filter(price -> date.equals(price.getPriceDate()))
            .map(StockPrice::getTicker)
            .collect(Collectors.toSet());
        List<String> missingTickers = holdings.stream()
            .filter(Objects::nonNull)
            .filter(holding -> runner.getLastCalibrationDate().equals(holding.getRebalanceDate()))
            .map(StrategyPortfolio::getTicker)
            .filter(Objects::nonNull)
            .filter(ticker -> !pricedTickers.contains(ticker))
            .distinct()
            .toList();
        if (!missingTickers.isEmpty()) {
            log.info("Loading retained holding prices for runner {} on {}: {}", runner.getName(), date, missingTickers);
            prices.addAll(stockPriceService.getStockPricesFromDate(date, missingTickers).stream()
                .filter(price -> date.equals(price.getPriceDate()))
                .toList());
        }
    }

    @SuppressWarnings("unchecked")
    public void loadSourceTableDataForTicker(Map<String,Object> context, RuleDTO rule, String ticker, LocalDate startDate){
        List<String> sourceTables = List.of(rule.getSourceTables().split(","));
        for (String sourceTable : sourceTables) {
            switch(sourceTable.trim() ){  
                case "STOCK_PRICE" -> {
                    List<StockPrice> existingStockPrices = (List<StockPrice>) context.computeIfAbsent("stockPriceList", k -> new ArrayList<>());
                    existingStockPrices.addAll(getStockPricesForTicker(ticker, startDate));
                }
                case "STOCK_STATS" -> {
                    List<StockStats> existingStockStats = (List<StockStats>) context.computeIfAbsent("stockStatsList", k -> new ArrayList<>());
                    existingStockStats.addAll(getStockStatsForTicker(ticker, startDate));
                }
                case "df" -> {
                    context.put("df", DF_DDMMMYYYY);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    public List<Map<String,Object>> loadSourceDestDataForTickers(RuleDTO rule, List<String> tickers, LocalDate startDate){

        List<Map<String, Object>> allContexts = new ArrayList<>(tickers.size());
        List<String> sourceTables = List.of(rule.getSourceTables().split(","));

        Map<String, List<StockPrice>> pricesByTicker = sourceTables.contains("STOCK_PRICE")
                ? stockPriceService.getStockPricesForTickers(tickers, startDate)
                : Collections.emptyMap();

        Map<String, List<StockStats>> statsByTicker = sourceTables.contains("STOCK_STATS")
                ? stockStatsService.getStockStatsForTickers(tickers, startDate)
                : Collections.emptyMap();

        tickers.forEach(ticker -> {
            Map<String, Object> context = new HashMap<>();
            for (String sourceTable : sourceTables) {
                switch(sourceTable.trim() ){
                    case "STOCK_PRICE" -> {
                        List<StockPrice> existingStockPrices = (List<StockPrice>) context.computeIfAbsent("stockPriceList", k -> new ArrayList<>());
                        existingStockPrices.addAll(pricesByTicker.get(ticker) == null? new ArrayList<StockPrice>(): pricesByTicker.get(ticker) );
                    }
                    case "STOCK_STATS" -> {
                        List<StockStats> existingStockStats = (List<StockStats>) context.computeIfAbsent("stockStatsList", k -> new ArrayList<>());
                        existingStockStats.addAll(statsByTicker.get(ticker) == null? new ArrayList<StockStats>():statsByTicker.get(ticker));
                    }
                    case "df" -> {
                        context.put("df", DF_DDMMMYYYY);
                    }
                    case "TRADING_DATES" ->{
                        context.put("tradingDatesList", getDistinctTradingDates().keySet());
                    }
                    case "STOCK" ->{
                        context.put("stock", stockService.getStockByTickerName(ticker));
                    }
                }
            }
            loadDestTable(context, rule, null);
            allContexts.add(context);
        });
        return allContexts;
    }

    public void loadDestTable(Map<String,Object> context, RuleDTO rule, String tickerListName){
        List<String> sourceTables = rule.getSourceTables() == null
            ? List.of()
            : List.of(rule.getSourceTables().split(","));
        String destinationTable = rule.getDestinationTable();
        if ("CA".equals(destinationTable) && sourceTables.contains("LOAD_CA")) {
            List<?> actions = (List<?>) context.get("loadCaList");
            context.put("caList", actions.stream().map(action -> new Ca())
                .collect(Collectors.toCollection(ArrayList::new)));
        }
        if("STOCK_PRICE".equals(destinationTable) && sourceTables.contains("LOAD_BSP_TICKER")){
            @SuppressWarnings("unchecked")
            List<LoadBspTickerDTO> bspList = (List<LoadBspTickerDTO>) context.get("bspList");
            if (bspList == null) {
                return;
            }
            Set<List<Object>> seen = new HashSet<>();
            List<StockPrice> target = bspList.stream()
                .filter(item -> item != null && seen.add(Arrays.asList(item.getTicker(), item.getPriceDate())))
                .map(item -> {
                    StockPrice sp = new StockPrice();
                    sp.setTicker(item.getTicker());
                    sp.setPriceDate(RuleFunctions.parseDate_ddMonyyyy(item.getPriceDate()));
                    return sp;
                })
                .collect(Collectors.toCollection(ArrayList::new));
            context.put("stockPriceList", target);
        }
        if("STOCK_STATS".equals(destinationTable) && sourceTables.contains("STOCK_PRICE")){
            List<?> stockPrices = (List<?>) context.get("stockPriceList");
            if (stockPrices != null) {
                List<StockStats> target = Stream.generate(StockStats::new)
                        .limit(stockPrices.size())
                        .collect(Collectors.toCollection(() -> new ArrayList<>(stockPrices.size())));
                context.put("stockStatsList", target);
            }
        }
        if("MOMENTUM_STATS".equals(destinationTable) && sourceTables.contains("STOCK_PRICE")){
            List<?> stockPrices = (List<?>) context.get("stockPriceList");
            if (stockPrices != null) {
                List<MomentumStats> target = Stream.generate(MomentumStats::new)
                        .limit(stockPrices.size())
                        .collect(Collectors.toCollection(() -> new ArrayList<>(stockPrices.size())));
                context.put("momentumStatsList", target);
            }
        }
        if("MOMENTUM_Z_STATS".equals(destinationTable) && sourceTables.contains("MOMENTUM_STATS")){
            context.put("momentumZStats", new MomentumZStats());
        }
       if("MOMENTUM_Z_STATS_SCORE".equals(destinationTable) && sourceTables.contains("MOMENTUM_Z_STATS")){
            List<?> momentumStatsList = (List<?>) context.get("momentumStatsList");
            if (momentumStatsList != null) {
                List<MomentumZStatsScore> target = Stream.generate(MomentumZStatsScore::new)
                        .limit(momentumStatsList.size())
                        .collect(Collectors.toCollection(() -> new ArrayList<>(momentumStatsList.size())));
                context.put("momentumZStatsScoreList", target);
            }else context.put("momentumZStatsScoreList", new ArrayList<>());
        }

        if (destinationTable != null) {
            for (String destination : destinationTable.split(",")) {
                switch (destination.trim()) {
                    case "STRATEGY_TRADE" -> context.put("strategyTradeList", new ArrayList<>());
                    case "STRATEGY_PORTFOLIO" -> context.computeIfAbsent("strategyPortfolioList", key -> new ArrayList<>());
                    case "STRATEGY_PORTFOLIO_BALANCE" -> context.computeIfAbsent("strategyPortfolioBalanceList", key -> new ArrayList<>());
                    default -> {
                    }
                }
            }
        }
    }

    public List<LoadBspTickerDTO> getLoaderBsp(LocalDate date, List<String> tickers){
        String baseUrl = this.loaderUrl + "/bsp/search?date={date}&tickers={ticker}&size={limit}&page={page}";
        List<LoadBspTickerDTO> bspTickers = new ArrayList<>();
        int currentPage = 0;
        BspSearchResponse pageResponse;
        tickers = (tickers != null && tickers.size()== 1 && tickers.get(0).equals("***ALL***"))? null: tickers;
        do {
            log.trace("--- Fetching Page {} ---", currentPage);
            String jsonResult = restTemplate.getForObject(
                baseUrl,
                String.class,
                date,
                tickers,
                properties.getPaginationPageSize(),
                currentPage
            );
            log.trace("JsonResult = {}", jsonResult);
            pageResponse = objectMapper.readValue(jsonResult, BspSearchResponse.class);
            List<LoadBspTickerDTO> loadBspTickers = pageResponse.getContent();
            log.trace("loadbsptickers {}",loadBspTickers);
            currentPage++;
            bspTickers.addAll(loadBspTickers);
            log.trace("Fetched records: " + (loadBspTickers != null ? loadBspTickers.size() : 0));
        } while (!pageResponse.isLast());
        return bspTickers;
    }

    public List<MomentumStats> getMomentumStatsForDate(LocalDate date, List<String> tickers){
        int pageNumber = 0, pageSize = properties.getPaginationPageSize();
        Page<MomentumStats> momentumStatsPage;
        List<MomentumStats> momentumStats = new ArrayList<>();
        do {
            PageRequest pageable = PageRequest.of(pageNumber, pageSize);
            momentumStatsPage = momentumStatsService.getMomentumStatsForDate(date, tickers, pageable);
            momentumStats.addAll(momentumStatsPage.getContent());
            pageNumber++;
        } while (momentumStatsPage.hasNext());
        return momentumStats;
    }

    public MomentumZStats getMomentumZStatsForDate(LocalDate date, String tickerListName){
        MomentumZStats momentumZStats = momentumStatsService.getMomentumZStatsForDate(date, tickerListName);
        return momentumZStats;
    }

    public List<StockPrice> getStockPricesForTicker(String ticker, LocalDate date){
        int pageNumber = 0, pageSize = properties.getPaginationPageSize();
        Page<StockPrice> stockPricePage;
        List<StockPrice> stockPrices = new ArrayList<>();
        do {
            PageRequest pageable = PageRequest.of(pageNumber, pageSize);
            stockPricePage = stockPriceService.getByTicker(ticker, date, pageable);
            stockPrices.addAll(stockPricePage.getContent());
            pageNumber++;
        } while (stockPricePage.hasNext());
        return stockPrices;
    }
    
    public List<StockStats> getStockStatsForTicker(String ticker, LocalDate date){
        int pageNumber = 0, pageSize = properties.getPaginationPageSize();
        Page<StockStats> stockStatsPage;
        List<StockStats> stockStats = new ArrayList<>();
        do {
            PageRequest pageable = PageRequest.of(pageNumber, pageSize);
            stockStatsPage = stockStatsService.findByTicker(ticker, date, pageable);
            stockStats.addAll(stockStatsPage.getContent());
            pageNumber++;
        } while (stockStatsPage.hasNext());
        return stockStats;
    }

}
