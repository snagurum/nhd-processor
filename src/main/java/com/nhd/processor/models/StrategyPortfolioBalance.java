package com.nhd.processor.models;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StrategyPortfolioBalance {

    private Long id;
    private BigDecimal balance;
    private BigDecimal portfolioValue;
    private BigDecimal sellValue;
    private BigDecimal buyValue;
    private LocalDate rebalanceDate;
    private String incomingTickers;
    private String outgoingTickers;
    private Long strategyRunnerId;
}
