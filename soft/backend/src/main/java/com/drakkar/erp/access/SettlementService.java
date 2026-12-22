package com.drakkar.erp.access;

import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.shared.DomainException;
import com.drakkar.erp.infrastructure.PasswordHasher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

@Service
public class SettlementService {
    private final SettlementDao dao;
    private final ApplicationEventPublisher events;
    private final PasswordHasher passwordHasher;
    private final String provisioningKey;

    public SettlementService(
            SettlementDao dao,
            ApplicationEventPublisher events,
            PasswordHasher passwordHasher,
            @Value("${drakkar.provisioning-key}") String provisioningKey
    ) {
        this.dao = dao;
        this.events = events;
        this.passwordHasher = passwordHasher;
        this.provisioningKey = provisioningKey;
    }

    @Transactional
    public ApiModels.ProvisionSettlementResponse provision(
            String suppliedKey,
            ApiModels.ProvisionSettlementRequest request
    ) {
        requireProvisioningKey(suppliedKey);
        String settlementName = request.settlementName().trim();
        String username = request.username().trim().toLowerCase(Locale.ROOT);
        if (dao.usernameExists(username)) {
            throw DomainException.conflict("USERNAME_ALREADY_EXISTS", "Логин уже используется");
        }

        PasswordHasher.EncodedPassword password = passwordHasher.encode(
                request.password().toCharArray());
        Long settlementId = dao.createSettlement(settlementName);
        Long jarlId = dao.createUser(
                request.jarlDisplayName().trim(), username, password.salt(), password.hash());
        dao.addJarlMembership(settlementId, jarlId);
        events.publishEvent(new SettlementProvisioned(settlementId, settlementName));
        return new ApiModels.ProvisionSettlementResponse(settlementId, settlementName, username);
    }

    private void requireProvisioningKey(String suppliedKey) {
        byte[] expected = provisioningKey.getBytes(StandardCharsets.UTF_8);
        byte[] actual = suppliedKey == null
                ? new byte[0]
                : suppliedKey.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new DomainException(
                    "PROVISIONING_FORBIDDEN",
                    "Операция подключения поселения недоступна",
                    HttpStatus.FORBIDDEN);
        }
    }
}
