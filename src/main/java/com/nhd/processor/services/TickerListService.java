package com.nhd.processor.services;

import com.nhd.processor.models.TickerList;
import com.nhd.processor.repository.TickerListRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TickerListService {

    private final TickerListRepository tickerListRepository;

    public Optional<TickerList> getTickerList(String name) {
        return getTickerList(name, null);
    }

    public Optional<TickerList> getTickerList(String name, LocalDate date) {
        return tickerListRepository.findEffectiveVersion(name, date);
    }
}