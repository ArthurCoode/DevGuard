package com.devguard.organization;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MembershipPolicyTest {

    @Test
    void ownerGerenciaQualquerUm() {
        for (Role target : Role.values()) {
            assertTrue(MembershipPolicy.canManage(Role.OWNER, target));
            assertTrue(MembershipPolicy.canGrant(Role.OWNER, target));
        }
    }

    @Test
    void adminGerenciaAteAdminMasNaoOwner() {
        assertTrue(MembershipPolicy.canManage(Role.ADMIN, Role.VIEWER));
        assertTrue(MembershipPolicy.canManage(Role.ADMIN, Role.ADMIN));
        assertFalse(MembershipPolicy.canManage(Role.ADMIN, Role.OWNER));
    }

    @Test
    void adminNaoConcedeOwner() {
        assertTrue(MembershipPolicy.canGrant(Role.ADMIN, Role.ADMIN));
        assertFalse(MembershipPolicy.canGrant(Role.ADMIN, Role.OWNER));
    }

    @Test
    void developerEViewerNaoGerenciamNinguem() {
        for (Role target : Role.values()) {
            assertFalse(MembershipPolicy.canManage(Role.DEVELOPER, target));
            assertFalse(MembershipPolicy.canManage(Role.VIEWER, target));
            assertFalse(MembershipPolicy.canGrant(Role.DEVELOPER, target));
        }
    }
}
