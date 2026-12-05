package com.devguard.organization;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoleTest {

    @Test
    void cadaPapelIncluiOsPapeisAbaixo() {
        assertTrue(Role.OWNER.isAtLeast(Role.ADMIN));
        assertTrue(Role.ADMIN.isAtLeast(Role.DEVELOPER));
        assertTrue(Role.DEVELOPER.isAtLeast(Role.VIEWER));
    }

    @Test
    void papelAtendeASiMesmo() {
        for (Role role : Role.values()) {
            assertTrue(role.isAtLeast(role));
        }
    }

    @Test
    void papelInferiorNaoAtendePapelSuperior() {
        assertFalse(Role.VIEWER.isAtLeast(Role.DEVELOPER));
        assertFalse(Role.DEVELOPER.isAtLeast(Role.ADMIN));
        assertFalse(Role.ADMIN.isAtLeast(Role.OWNER));
    }
}
