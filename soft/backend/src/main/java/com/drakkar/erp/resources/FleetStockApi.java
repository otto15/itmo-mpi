package com.drakkar.erp.resources;

import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.dto.ApiModels;

import java.time.Instant;
import java.util.List;

public interface FleetStockApi {
    void lockStock(Long settlementId);

    FleetStockStatus inspect(ResourceInspection query);

    void consume(ConsumeSupplies command);

    void receive(Long settlementId, List<ResourceAmount> amounts);

    Long reserveForExpedition(Long settlementId, Long expeditionId, Long userId, List<ResourceAmount> needs,
                              Instant at, Instant expiresAt);

    void releaseExpedition(Long expeditionId, Instant at);

    Instant activeExpeditionReserveExpiry(Long expeditionId, Instant at);

    List<ReservationInfo> expeditionReservations(Long expeditionId, Instant at);

    List<ExpiredReservation> expiredReservations();

    boolean expire(Long reservationId, Instant at);

    boolean lockReadyShip(Long settlementId, Long shipId);

    ShipOrder orderShip(Long settlementId, Long expeditionId, String shipName, String shipTypeCode, Long requestedBy);

    void detachOrder(Long settlementId, Long expeditionId, Long shipId);

    List<ShipCard> ships(Long settlementId, Instant at);

    List<ShipTypeCard> shipTypes();

    List<StockLevel> stock(Long settlementId, Instant at);

    void updateStock(AuthenticatedUser actor, String resource, ApiModels.StockUpdateRequest request);
}
