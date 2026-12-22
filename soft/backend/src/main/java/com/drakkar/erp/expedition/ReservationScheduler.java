package com.drakkar.erp.expedition;

import com.drakkar.erp.resources.FleetStockApi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ReservationScheduler {
    private static final Logger log = LoggerFactory.getLogger(ReservationScheduler.class);
    private final FleetStockApi stock;
    private final PreparationCommands preparation;

    public ReservationScheduler(FleetStockApi stock, PreparationCommands preparation) {
        this.stock = stock;
        this.preparation = preparation;
    }

    @Scheduled(fixedDelayString = "${drakkar.reservations.sweep-ms}")
    public void releaseExpired() {
        for (var candidate : stock.expiredReservations()) {
            try {
                preparation.expireReservation(candidate);
            } catch (RuntimeException ex) {
                log.warn("Could not release reservation {}", candidate.id(), ex);
            }
        }
    }
}
