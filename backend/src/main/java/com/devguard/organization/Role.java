package com.devguard.organization;

/**
 * Papéis da spec (3.4). Os nomes precisam bater exatamente com o CHECK
 * da tabela memberships, porque são salvos como texto (EnumType.STRING).
 *
 * A hierarquia é explícita no "level": cada papel pode tudo o que os
 * papéis abaixo dele podem. Assim a regra "precisa ser pelo menos ADMIN"
 * vira uma comparação simples, sem listas de papéis espalhadas no código.
 *
 * Por que um campo e não a ordem de declaração (ordinal())? Porque se alguém
 * reordenar as constantes um dia, as permissões mudariam sem ninguém perceber.
 */
public enum Role {
    VIEWER(10),
    DEVELOPER(20),
    ADMIN(30),
    OWNER(40);

    private final int level;

    Role(int level) {
        this.level = level;
    }

    public boolean isAtLeast(Role minimum) {
        return this.level >= minimum.level;
    }
}
