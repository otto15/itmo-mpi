package com.drakkar.erp.infrastructure;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

@Repository
public class DatabaseClock {
    private final NamedParameterJdbcTemplate jdbc;

    public DatabaseClock(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Instant now() {
        return jdbc.queryForObject("select clock_timestamp()", Map.of(), Timestamp.class).toInstant();
    }
}
