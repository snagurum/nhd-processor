package com.nhd.processor.repository;

import com.nhd.processor.models.TickerList;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;


public interface TickerListRepository extends JpaRepository<TickerList, Long> {
    @Query(value = """
            SELECT *
            FROM re.ticker_list
            WHERE name = :name
              AND active_from < COALESCE(CAST(:date AS date), CURRENT_DATE) + 1
            ORDER BY active_from DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<TickerList> findEffectiveVersion(@Param("name") String name, @Param("date") LocalDate date);
} 