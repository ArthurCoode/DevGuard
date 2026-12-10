package com.devguard.organization;

/**
 * Ninguém concede ou mexe em algo acima do próprio nível: sem isso, um ADMIN poderia se promover a OWNER
 * e remover o dono da empresa.
 */
public final class MembershipPolicy {

    private MembershipPolicy() {
    }

    public static boolean canManage(Role actor, Role target) {
        return actor.isAtLeast(Role.ADMIN) && actor.isAtLeast(target);
    }

    public static boolean canGrant(Role actor, Role granted) {
        return actor.isAtLeast(Role.ADMIN) && actor.isAtLeast(granted);
    }
}
