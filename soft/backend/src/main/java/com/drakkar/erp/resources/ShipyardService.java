package com.drakkar.erp.resources;

import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.audit.AuditLog;
import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.infrastructure.DatabaseClock;
import com.drakkar.erp.infrastructure.TransactionSupport;
import com.drakkar.erp.shared.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class ShipyardService implements ShipyardCommands {
    private final FleetDao fleet;
    private final StockDao stock;
    private final ReservationDao reservations;
    private final FleetStockService fleetStock;
    private final TransactionSupport transactions;
    private final DatabaseClock clock;
    private final AuditLog audit;

    public ShipyardService(FleetDao fleet, StockDao stock, ReservationDao reservations, FleetStockService fleetStock,
                           TransactionSupport transactions, DatabaseClock clock, AuditLog audit) {
        this.fleet = fleet;
        this.stock = stock;
        this.reservations = reservations;
        this.fleetStock = fleetStock;
        this.transactions = transactions;
        this.clock = clock;
        this.audit = audit;
    }

    @Override
    @Transactional
    public void completeStage(AuthenticatedUser actor, Long shipId, ApiModels.CompleteStageRequest request) {
        transactions.lockSettlement(actor.settlementId());
        ShipState ship = fleet.findShipForUpdate(actor.settlementId(), shipId);
        if (ship == null) {
            throw DomainException.notFound("Корабль");
        }
        if (ship.version() != request.expectedVersion()) {
            throw DomainException.conflict("STALE_SHIP_STAGE", "Этап корабля уже был изменён");
        }
        if (ship.isCompleted()) {
            throw DomainException.conflict("SHIP_ALREADY_COMPLETED", "Корабль уже готов к спуску");
        }
        if (ship.needsBlessing()) {
            throw DomainException.conflict("BLESSING_REQUIRED", "Ожидается благословение Жреца");
        }

        List<ShipRequirement> locked = fleet.lockStageRequirements(actor.settlementId(), shipId, ship.stage());
        Instant at = clock.now();
        List<ShipRequirement> requirements = locked.stream()
                .map(item -> new ShipRequirement(item.resource(), item.required(),
                        fleetStock.available(actor.settlementId(), item.resource(), at)
                                + reservations.ownStageReserved(shipId, ship.stage(), item.resource(), at)))
                .toList();
        for (ShipRequirement requirement : requirements) {
            if (!requirement.isSatisfied()) {
                throw DomainException.conflict(
                        "INSUFFICIENT_STOCK",
                        "Недостаточно ресурсов на складе для закрытия этапа: " + requirement.resource()
                                + " — нужно " + requirement.required()
                                + ", доступно " + requirement.available());
            }
        }

        for (ShipRequirement requirement : requirements) {
            if (!stock.deduct(actor.settlementId(), requirement.resource(), requirement.required())) {
                throw DomainException.conflict("INSUFFICIENT_STOCK", "Недостаточно ресурса " + requirement.resource());
            }
        }
        reservations.consumeStage(shipId, ship.stage(), at);
        fleet.advanceShip(actor.settlementId(), shipId);
        if (ship.stage() == 3) {
            fleet.markBuildRequestReady(actor.settlementId(), shipId);
        }
        audit.append(actor, "SHIP_STAGE_COMPLETED", "SHIP", shipId, Map.of(
                "from", ship.stage(),
                "to", ship.stage() + 1,
                "completedStage", ship.stage(),
                "resourcesWrittenOff", requirements.size(),
                "result", "APPLIED"));
    }

    @Override
    @Transactional
    public void bless(AuthenticatedUser actor, Long shipId) {
        transactions.lockSettlement(actor.settlementId());
        if (!fleet.blessShip(actor.settlementId(), shipId)) {
            throw DomainException.conflict(
                    "BLESSING_NOT_APPLICABLE",
                    "Благословение доступно перед финальным этапом");
        }
        audit.append(actor, "SHIP_BLESSED", "SHIP", shipId, Map.of("from", false, "to", true, "result", "APPLIED"));
    }
}
