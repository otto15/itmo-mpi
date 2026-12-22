package com.drakkar.erp.access;

import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.infrastructure.PasswordHasher;
import com.drakkar.erp.shared.DomainException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Service
public class AuthService implements AccessApi {
    public static final Duration SESSION_TTL = Duration.ofHours(8);

    private final AuthDao dao;
    private final SettlementDao settlements;
    private final SettlementService provisioning;
    private final PasswordHasher passwordHasher;
    private final PasswordHasher.EncodedPassword absentAccount;
    private final SecureRandom random = new SecureRandom();

    public AuthService(AuthDao dao, SettlementDao settlements, SettlementService provisioning,
                       PasswordHasher passwordHasher) {
        this.dao = dao;
        this.settlements = settlements;
        this.provisioning = provisioning;
        this.passwordHasher = passwordHasher;
        this.absentAccount = passwordHasher.encode(newToken().toCharArray());
    }

    @Override
    @Transactional
    public ApiModels.LoginResponse login(ApiModels.LoginRequest request) {
        AuthDao.Account account = dao.findEnabledAccount(request.username().trim());
        byte[] salt = account == null ? absentAccount.salt() : account.salt();
        byte[] hash = account == null ? absentAccount.hash() : account.passwordHash();
        boolean matches = passwordHasher.matches(request.password().toCharArray(), salt, hash);
        if (account == null || !matches) {
            throw new DomainException(
                    "INVALID_CREDENTIALS",
                    "Неверный логин или пароль",
                    HttpStatus.UNAUTHORIZED);
        }

        String token = newToken();
        Instant expiresAt = Instant.now().plus(SESSION_TTL);
        dao.createSession(tokenHash(token), account.id(), account.settlementId(), expiresAt);
        return new ApiModels.LoginResponse(
                token, expiresAt, account.id(), account.displayName(), account.role().name());
    }

    @Override
    public AuthenticatedUser authenticate(String token) {
        AuthenticatedUser user = dao.findActiveSessionUser(tokenHash(token));
        if (user == null) {
            throw new DomainException(
                    "SESSION_INVALID",
                    "Сессия отсутствует или истекла",
                    HttpStatus.UNAUTHORIZED);
        }
        return user;
    }

    @Override
    public AuthenticatedUser sessionUser(String tokenHash) {
        return dao.findActiveSessionUser(tokenHash);
    }

    @Override
    @Transactional
    public void logout(String token) {
        dao.revokeSession(tokenHash(token));
    }

    @Override
    public ApiModels.ProvisionSettlementResponse provision(
            String provisioningKey, ApiModels.ProvisionSettlementRequest request) {
        return provisioning.provision(provisioningKey, request);
    }

    @Override
    public boolean lockMember(Long settlementId, Long userId, Role role) {
        return settlements.lockMember(settlementId, userId, role);
    }

    @Override
    public List<Member> members(Long settlementId, Role role) {
        return settlements.members(settlementId, role);
    }

    @Override
    public Map<Long, String> displayNames(Long settlementId, Collection<Long> userIds) {
        return settlements.displayNames(settlementId, userIds);
    }

    @Override
    public String tokenHash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 недоступен", exception);
        }
    }

    private String newToken() {
        byte[] rawToken = new byte[32];
        random.nextBytes(rawToken);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(rawToken);
    }
}
