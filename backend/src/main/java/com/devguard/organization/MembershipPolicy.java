package com.devguard.organization;

/**
 * Regras de quem pode gerenciar quem. Classe pura (sem Spring, sem banco)
 * para que as regras sejam fáceis de ler e de testar.
 *
 * Princípio: ninguém concede ou mexe em algo acima do próprio nível.
 *  - Um ADMIN gerencia VIEWERs, DEVELOPERs e outros ADMINs, mas não OWNERs.
 *  - Um ADMIN não pode promover ninguém a OWNER (nem a si mesmo).
 *  - Só um OWNER mexe em OWNERs.
 * Sem isso, um ADMIN poderia se promover a OWNER e remover o dono da empresa.
 */
public final class MembershipPolicy {

    private MembershipPolicy() {
    }

    /** O autor pode alterar ou remover um membro que tem o papel {@code target}? */
    public static boolean canManage(Role actor, Role target) {
        return actor.isAtLeast(Role.ADMIN) && actor.isAtLeast(target);
    }

    /** O autor pode conceder o papel {@code granted} (em convite ou mudança de papel)? */
    public static boolean canGrant(Role actor, Role granted) {
        return actor.isAtLeast(Role.ADMIN) && actor.isAtLeast(granted);
    }
}
