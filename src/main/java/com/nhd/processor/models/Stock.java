package com.nhd.processor.models;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@NoArgsConstructor
public class Stock {

    private Long id;

    private String ticker;

    private String name;

    private String series;

    private LocalDate dateOfListing;

    private boolean historyLoaded;

    private boolean active;
}
