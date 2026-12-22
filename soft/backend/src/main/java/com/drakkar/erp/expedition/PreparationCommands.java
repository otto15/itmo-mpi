package com.drakkar.erp.expedition;

import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.resources.ExpiredReservation;

public interface PreparationCommands {
    void savePlan(AuthenticatedUser actor, Long expeditionId, ApiModels.PreparationRequest request);

    Long reserve(AuthenticatedUser actor, Long expeditionId, ApiModels.ReserveRequest request);

    void assignShip(AuthenticatedUser actor, Long expeditionId, Long shipId);

    void removeShip(AuthenticatedUser actor, Long expeditionId, Long shipId);

    Long requestShip(AuthenticatedUser actor, Long expeditionId, ApiModels.RequestShipRequest request);

    void expireReservation(ExpiredReservation candidate);
}
