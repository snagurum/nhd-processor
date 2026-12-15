package com.nhd.processor.models;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class LoadCa {
    private String symbol;
    private String companyName;
    private String series;
    private String purpose;
    private BigDecimal faceValue;
    private LocalDate exDate;
    private LocalDate recordDate;
    private String bookClosureStartDate;
    private String bookClosureEndDate;
}
