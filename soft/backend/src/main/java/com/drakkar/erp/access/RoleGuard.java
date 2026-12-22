package com.drakkar.erp.access;

import com.drakkar.erp.shared.DomainException;

import java.util.Arrays;

public final class RoleGuard {
    private RoleGuard() {
    }

    public static void require(Role actual, Role... allowed) {
        if (Arrays.stream(allowed).noneMatch(actual::equals)) {
            throw DomainException.forbidden("Операция недоступна для роли " + actual);
        }
    }
}
