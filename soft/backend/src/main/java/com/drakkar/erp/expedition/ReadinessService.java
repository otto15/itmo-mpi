package com.drakkar.erp.expedition;

import com.drakkar.erp.dto.ApiModels.Blocker;
import com.drakkar.erp.dto.ApiModels.ReadinessView;
import com.drakkar.erp.resources.FleetStockStatus;
import com.drakkar.erp.resources.ResourceAmount;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class ReadinessService {
    public ReadinessView check(PreparationData plan, FleetStockStatus facts) {
        List<Blocker> blockers = new ArrayList<>();
        if (!plan.isInPreparation())
            blockers.add(new Blocker("EXPEDITION_NOT_IN_PREPARATION", "Поход уже не находится в подготовке"));
        if (facts.unfinishedShips() > 0)
            blockers.add(new Blocker("FLEET_NOT_READY", "Во флоте есть недостроенные корабли"));
        int capacity = facts.readyCapacity();
        if (capacity == 0 || capacity < plan.crew().invited())
            blockers.add(new Blocker("FLEET_CAPACITY_INSUFFICIENT", "Недостаточно мест в готовом флоте"));
        if (!plan.crew().hasConfirmedMembers())
            blockers.add(new Blocker("CREW_NOT_CONFIRMED", "Нужен хотя бы один подтверждённый участник"));
        if (plan.crew().hasPendingDecisions())
            blockers.add(new Blocker("CREW_DECISIONS_PENDING", "Не все участники ответили на назначение"));
        if (!RouteRules.isComplete(plan.route()))
            blockers.add(new Blocker("ROUTE_REQUIRED", "Укажите маршрут и расстояния между точками"));
        if (plan.needs().isEmpty())
            blockers.add(new Blocker("SUPPLIES_REQUIRED", "Укажите необходимые припасы"));
        for (ResourceAmount need : plan.needs()) {
            if (facts.reservedFor(need.resource()) < need.quantity()) {
                blockers.add(new Blocker("RESERVATION_REQUIRED", "Нет действующего резерва: " + need.resource()));
            } else if (facts.availableOf(need.resource()) < 0) {
                blockers.add(new Blocker("INSUFFICIENT_STOCK", "На складе недостаточно ресурса " + need.resource()));
            }
        }
        return new ReadinessView(blockers.isEmpty(), blockers);
    }
}
