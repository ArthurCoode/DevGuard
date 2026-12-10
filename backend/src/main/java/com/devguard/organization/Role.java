package com.devguard.organization;

/**
 * Os nomes precisam bater com o CHECK da tabela memberships (EnumType.STRING).
 * Hierarquia por um campo e não por ordinal(): reordenar as constantes não pode mudar permissões.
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
