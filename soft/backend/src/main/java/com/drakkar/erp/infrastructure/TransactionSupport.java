package com.drakkar.erp.infrastructure;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Map;

@Repository
public class TransactionSupport {
    private final NamedParameterJdbcTemplate jdbc;

    public TransactionSupport(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lockSettlement(Long settlementId) {
        jdbc.queryForObject("select id from settlement where id = :id for update",
                Map.of("id", settlementId), Long.class);
    }
}
