package com.nhd.processor.models;

import com.fasterxml.jackson.annotation.JsonProperty;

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
public class StrategyPortfolio {

    private Long id;
    private String ticker;
    private BigDecimal quantity;
    private BigDecimal averagePrice;
    @JsonProperty("date")
    private LocalDate executionDate;
    private LocalDate rebalanceDate;
    private LocalDate inActiveDate;
    private Long strategyRunnerId;
}
