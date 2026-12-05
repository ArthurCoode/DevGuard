package com.devguard.organization;

/**
 * Papéis da spec (3.4). Os nomes precisam bater exatamente com o CHECK
 * da tabela memberships, porque são salvos como texto (EnumType.STRING).
 */
public enum Role {
    OWNER,
    ADMIN,
    DEVELOPER,
    VIEWER
}
