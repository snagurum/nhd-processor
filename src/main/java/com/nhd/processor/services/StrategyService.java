package com.nhd.processor.services;

import com.nhd.processor.models.StrategyPortfolio;
import com.nhd.processor.models.StrategyPortfolioBalance;
import com.nhd.processor.models.StrategyRunner;
import com.nhd.processor.models.StrategyTrade;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class StrategyService {

    private final StrategyDataClient client;

    public StrategyPortfolio savePortfolio(StrategyPortfolio portfolio) {
        return client.save("/api/v1/strategy-portfolios", portfolio.getId(), portfolio, StrategyPortfolio.class);
    }

    public StrategyTrade saveTrade(StrategyTrade trade) {
        return client.save("/api/v1/strategy-trades", trade.getId(), trade, StrategyTrade.class);
    }

    public List<StrategyRunner> saveStrategyRunners(List<StrategyRunner> strategyRunners) {
        return client.saveAll("/api/v1/strategy-runner/bulk", strategyRunners, new ParameterizedTypeReference<>() {});
    }

    public List<StrategyPortfolioBalance> saveStrategyPortfolioBalances(List<StrategyPortfolioBalance> strategyPortfolioBalances) {
        return client.saveAll("/api/v1/strategy-portfolio-balances/bulk", strategyPortfolioBalances, new ParameterizedTypeReference<>() {});
    }

    public List<StrategyPortfolio> savePortfolios(List<StrategyPortfolio> portfolios) {
        return client.saveAll("/api/v1/strategy-portfolios/bulk", portfolios, new ParameterizedTypeReference<>() {});
    }

    public List<StrategyTrade> saveTrades(List<StrategyTrade> trades) {
        return client.saveAll("/api/v1/strategy-trades/bulk", trades, new ParameterizedTypeReference<>() {});
    }

    public List<StrategyPortfolio> getStrategyPortfolios(String strategyRunnerName) {
        return findRunnerId(strategyRunnerName)
            .map(id -> client.get("/api/v1/strategy-portfolios?strategyRunnerId={id}",
                new ParameterizedTypeReference<List<StrategyPortfolio>>() {}, id))
            .orElseGet(List::of);
    }

    public List<StrategyPortfolioBalance> getStrategyPortfolioBalances(String strategyRunnerName) {
        return findRunnerId(strategyRunnerName)
            .map(id -> client.get("/api/v1/strategy-portfolio-balances?strategyRunnerId={id}",
                new ParameterizedTypeReference<List<StrategyPortfolioBalance>>() {}, id))
            .orElseGet(List::of);
    }

    public List<StrategyTrade> getStrategyTrades(String strategyRunnerName) {
        return findRunnerId(strategyRunnerName)
            .map(id -> client.get("/api/v1/strategy-trades?strategyRunnerId={id}",
                new ParameterizedTypeReference<List<StrategyTrade>>() {}, id))
            .orElseGet(List::of);
    }

    public void deleteStrategyRecords(Long strategyRunnerId) {
        if (strategyRunnerId == null || strategyRunnerId <= 0) {
            throw new IllegalArgumentException("A positive strategyRunnerId is required");
        }
        client.delete("/api/v1/strategy-runner/{id}/records", strategyRunnerId);
    }
    private Optional<Long> findRunnerId(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Strategy runner name is required");
        }
        List<StrategyRunner> matches = client.get("/api/v1/strategy-runner",
                new ParameterizedTypeReference<List<StrategyRunner>>() {})
            .stream()
            .filter(runner -> name.equals(runner.getName()))
            .limit(2)
            .toList();
        if (matches.size() > 1) {
            throw new IllegalArgumentException("Strategy runner name is ambiguous: " + name);
        }
        return matches.stream()
            .map(runner -> Objects.requireNonNull(runner.getId(), "Strategy runner response is missing an id"))
            .findFirst();
    }
}
