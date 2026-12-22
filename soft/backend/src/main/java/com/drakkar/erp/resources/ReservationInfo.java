package com.drakkar.erp.resources;

import java.time.Instant;
import java.util.List;

public record ReservationInfo(Long id, String status, Instant expiresAt, List<ResourceAmount> resources) {
}
