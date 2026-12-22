package com.drakkar.erp.expedition;

import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.resources.ReservationInfo;
import com.drakkar.erp.resources.ResourceAmount;

import java.time.Instant;
import java.util.List;

public record PreparationDetails(
        List<RoutePoint> route,
        List<ResourceAmount> needs,
        List<ReservationInfo> reservations,
        ApiModels.ReadinessView readiness,
        Instant startedAt,
        String snapshot
) {
}
