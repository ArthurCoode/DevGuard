-- =============================================================================
-- V4 — Event Intelligence, parte 1: chaves de API, eventos e rejeições
-- =============================================================================

-- Garante que (id, project_id) de um ambiente possa ser referenciado junto,
-- para que um evento NUNCA aponte para o ambiente de outro projeto.
ALTER TABLE environments
    ADD CONSTRAINT uq_environments_id_project UNIQUE (id, project_id);

-- -----------------------------------------------------------------------------
-- Chaves de API: é com elas que os SISTEMAS dos clientes enviam eventos.
-- Usuários usam JWT; máquinas usam chave de API. Cada chave pertence a UM
-- projeto, então a própria chave já diz de onde o evento vem.
-- -----------------------------------------------------------------------------
CREATE TABLE api_keys (
    id                  UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id     UUID         NOT NULL,
    project_id          UUID         NOT NULL,
    name                VARCHAR(80)  NOT NULL,
    -- Início da chave, exibido na tela para o usuário reconhecer qual é qual
    -- ("dg_3fA9kQ2x…"). Não permite reconstruir a chave.
    prefix              VARCHAR(16)  NOT NULL,
    key_hash            VARCHAR(64)  NOT NULL UNIQUE,
    created_by_user_id  UUID         REFERENCES users (id) ON DELETE SET NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_used_at        TIMESTAMPTZ,
    revoked_at          TIMESTAMPTZ,
    CONSTRAINT fk_api_keys_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE
);

CREATE INDEX ix_api_keys_project ON api_keys (project_id);

-- -----------------------------------------------------------------------------
-- Eventos recebidos (spec 6.2).
-- -----------------------------------------------------------------------------
CREATE TABLE events (
    id                 UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id    UUID          NOT NULL,
    project_id         UUID          NOT NULL,
    environment_id     UUID          NOT NULL,

    -- Id do evento no sistema de ORIGEM. É a chave de idempotência:
    -- o mesmo external_id enviado duas vezes é o MESMO evento.
    external_id        VARCHAR(200)  NOT NULL,
    name               VARCHAR(200)  NOT NULL,
    source             VARCHAR(120)  NOT NULL,
    correlation_id     VARCHAR(200),
    status             VARCHAR(10)   NOT NULL CHECK (status IN ('SUCCESS', 'FAILURE')),
    error_message      TEXT,

    occurred_at        TIMESTAMPTZ   NOT NULL,              -- quando aconteceu na origem
    received_at        TIMESTAMPTZ   NOT NULL DEFAULT now(), -- quando chegou aqui

    payload            JSONB,
    metadata           JSONB,
    api_key_id         UUID          REFERENCES api_keys (id) ON DELETE SET NULL,

    -- Reenvios do mesmo evento: contados, não duplicados (spec 6.5).
    duplicate_count    INTEGER       NOT NULL DEFAULT 0,
    last_duplicate_at  TIMESTAMPTZ,

    CONSTRAINT uq_events_project_external UNIQUE (project_id, external_id),
    CONSTRAINT fk_events_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE,
    CONSTRAINT fk_events_environment
        FOREIGN KEY (environment_id, project_id)
        REFERENCES environments (id, project_id) ON DELETE CASCADE
);

-- Listagem padrão: "eventos mais recentes do projeto". A ordem do índice é a
-- mesma da consulta, então o PostgreSQL lê direto do índice, sem ordenar.
CREATE INDEX ix_events_project_received ON events (project_id, received_at DESC, id DESC);

-- Timeline de uma operação. Parcial: eventos sem correlação não ocupam espaço.
CREATE INDEX ix_events_project_correlation ON events (project_id, correlation_id, occurred_at)
    WHERE correlation_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- Eventos rejeitados (spec 6.5 e regra 9: "não descartar silenciosamente
-- eventos inválidos"). Guardamos o motivo e um trecho do corpo recebido,
-- para o cliente conseguir descobrir o que o sistema dele está enviando errado.
-- -----------------------------------------------------------------------------
CREATE TABLE rejected_events (
    id               UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID          NOT NULL,
    project_id       UUID          NOT NULL,
    api_key_id       UUID          REFERENCES api_keys (id) ON DELETE SET NULL,
    received_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    reason           VARCHAR(200)  NOT NULL,
    errors           JSONB         NOT NULL DEFAULT '[]'::jsonb,
    raw_body         TEXT,
    ip_address       VARCHAR(45),
    CONSTRAINT fk_rejected_events_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE
);

CREATE INDEX ix_rejected_events_project_received ON rejected_events (project_id, received_at DESC);
