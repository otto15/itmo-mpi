package com.drakkar.erp.resources;

public record ExpiredReservation(Long id, Long settlementId, Long expeditionId, Long shipId) {
}
