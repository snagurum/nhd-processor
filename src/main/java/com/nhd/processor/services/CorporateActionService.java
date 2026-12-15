package com.nhd.processor.services;

import com.nhd.processor.models.Ca;
import com.nhd.processor.models.LoadCa;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CorporateActionService {
    private final NamedParameterJdbcTemplate jdbc;

    public List<LoadCa> loadFrom(LocalDate fromDate, List<String> tickers) {
        String sql = """
            select distinct symbol, company_name, series, purpose, face_value::numeric(10,2) as face_value,
                   ex_date::date as ex_date, nullif(trim(record_date), '-')::date as record_date,
                   book_closure_start_date, book_closure_end_date
            from lt.load_ca where ex_date::date >= :fromDate
            """;
        boolean filter = tickers != null && !tickers.isEmpty();
        return jdbc.query(filter ? sql + " and symbol in (:tickers)" : sql,
            filter ? Map.of("fromDate", fromDate, "tickers", tickers) : Map.of("fromDate", fromDate),
            BeanPropertyRowMapper.newInstance(LoadCa.class));
    }

    @Transactional
    public void saveAll(List<Ca> actions) {
        if (actions.isEmpty()) {
            return;
        }
        jdbc.getJdbcOperations().execute("create temporary table if not exists ca_batch (like nse.ca) on commit drop");
        jdbc.batchUpdate("""
            insert into ca_batch (symbol, company_name, series, purpose, face_value, ex_date, record_date,
                                  bonus, split, book_closure_start_date, book_closure_end_date)
            values (:symbol, :companyName, :series, :purpose, :faceValue, :exDate, :recordDate,
                    :bonus, :split, :bookClosureStartDate, :bookClosureEndDate)
            """, SqlParameterSourceUtils.createBatch(actions));
        jdbc.getJdbcOperations().execute("lock table nse.ca in share row exclusive mode");
        jdbc.getJdbcOperations().update("""
            insert into nse.ca select * from ca_batch except select * from nse.ca
            """);
    }
}
