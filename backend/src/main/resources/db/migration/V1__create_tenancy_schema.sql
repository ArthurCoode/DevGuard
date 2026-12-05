-- =============================================================================
-- V1 — Base multi-tenant da DevGuard
--
-- Modelo: banco compartilhado + schema compartilhado + coluna organization_id
-- em toda tabela que pertence a um cliente (tenant). Toda consulta desses dados
-- precisa filtrar por organization_id — é isso que garante a regra 14.1 da spec:
-- "nenhuma organização poderá acessar informações pertencentes a outra".
--
-- IDs são UUID (e não 1, 2, 3...) para que ninguém consiga "adivinhar" o ID
-- de um registro de outra organização trocando um número na URL.
-- =============================================================================

-- Organização = a empresa cliente (o tenant).
CREATE TABLE organizations (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(120) NOT NULL,
    slug        VARCHAR(80)  NOT NULL UNIQUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Usuário é GLOBAL (não tem organization_id): a mesma pessoa pode participar
-- de várias organizações (spec 3.3). O vínculo fica em memberships.
CREATE TABLE users (
    id                 UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    name               VARCHAR(120) NOT NULL,
    email              VARCHAR(254) NOT NULL,
    password_hash      VARCHAR(255) NOT NULL,
    email_verified_at  TIMESTAMPTZ,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- E-mail único sem diferenciar maiúsculas: "Arthur@x.com" e "arthur@x.com"
-- são a mesma conta.
CREATE UNIQUE INDEX ux_users_email ON users (lower(email));

-- Membership = "usuário X participa da organização Y com o papel Z".
-- O papel vale POR organização: alguém pode ser OWNER numa e VIEWER noutra.
CREATE TABLE memberships (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    user_id          UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role             VARCHAR(20) NOT NULL
                     CHECK (role IN ('OWNER', 'ADMIN', 'DEVELOPER', 'VIEWER')),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_memberships_org_user UNIQUE (organization_id, user_id)
);

-- Consulta frequente: "de quais organizações este usuário participa?"
CREATE INDEX ix_memberships_user ON memberships (user_id);

CREATE TABLE projects (
    id               UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    name             VARCHAR(120) NOT NULL,
    slug             VARCHAR(80)  NOT NULL,
    description      TEXT,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- O slug só precisa ser único DENTRO da organização.
    CONSTRAINT uq_projects_org_slug UNIQUE (organization_id, slug),
    -- Permite que outras tabelas referenciem (id, organization_id) juntos.
    CONSTRAINT uq_projects_id_org UNIQUE (id, organization_id)
);

CREATE TABLE environments (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID        NOT NULL,
    project_id       UUID        NOT NULL,
    name             VARCHAR(60) NOT NULL,
    slug             VARCHAR(60) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_environments_project_slug UNIQUE (project_id, slug),
    -- FK composta: o banco GARANTE que o ambiente pertence à mesma organização
    -- do projeto. Mesmo que o código tenha um bug, essa mistura é impossível.
    CONSTRAINT fk_environments_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE
);

-- Auditoria (spec 14.4): só recebe INSERT. Nunca editamos um registro de auditoria.
CREATE TABLE audit_logs (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Nulo para ações fora de uma organização (ex.: login).
    organization_id  UUID        REFERENCES organizations (id) ON DELETE CASCADE,
    -- Se o usuário for removido, o registro continua existindo, sem o autor.
    actor_user_id    UUID        REFERENCES users (id) ON DELETE SET NULL,
    action           VARCHAR(80) NOT NULL,
    target_type      VARCHAR(60),
    target_id        UUID,
    metadata         JSONB       NOT NULL DEFAULT '{}'::jsonb,
    ip_address       VARCHAR(45),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Consulta típica: "histórico da organização, do mais recente para o mais antigo".
CREATE INDEX ix_audit_logs_org_created ON audit_logs (organization_id, created_at DESC);
