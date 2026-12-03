package com.nhd.processor.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
@Entity
@Table(name = "Ticker_List", schema = "re", uniqueConstraints =
    @UniqueConstraint(name = "ticker_list_name_active_from_key", columnNames = {"name", "active_from"}))
public class TickerList {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "ticker_list", columnDefinition = "TEXT")
    private String tickerList;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "active_from", nullable = false)
    private LocalDate activeFrom = LocalDate.now();
}
