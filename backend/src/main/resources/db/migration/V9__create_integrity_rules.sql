-- =============================================================================
-- V9 — Regras de integridade (spec 7.3 e 7.4): o que comparar entre duas
-- fontes de dados, como comparar e com que frequência.
-- =============================================================================

-- Permite que outras tabelas apontem para (fonte, projeto) e não só para a
-- fonte: assim o BANCO garante que uma regra nunca usa fonte de outro projeto
-- (a mesma defesa em profundidade das FKs compostas das fases anteriores).
ALTER TABLE data_sources
    ADD CONSTRAINT uq_data_sources_id_project UNIQUE (id, project_id);

CREATE TABLE integrity_rules (
    id                  UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id     UUID           NOT NULL,
    project_id          UUID           NOT NULL,
    name                VARCHAR(120)   NOT NULL,
    description         VARCHAR(1000),

    left_source_id      UUID           NOT NULL,
    left_table          VARCHAR(200),               -- "schema.tabela" (só PostgreSQL)
    right_source_id     UUID           NOT NULL,
    right_table         VARCHAR(200),

    -- Chave, checagens e comparações (o RuleSpec do Java). JSONB porque a
    -- lista de comparações tem formato variável por tipo (tolerância, mapa de
    -- status...) e é lida e gravada sempre inteira, junto com a regra.
    config              JSONB          NOT NULL,

    frequency_minutes   INTEGER        NOT NULL CHECK (frequency_minutes BETWEEN 5 AND 10080),
    enabled             BOOLEAN        NOT NULL DEFAULT TRUE,
    next_run_at         TIMESTAMPTZ,                -- quando o job deve rodar a próxima vez (etapa 2.3)
    last_run_at         TIMESTAMPTZ,

    created_by_user_id  UUID           REFERENCES users (id) ON DELETE SET NULL,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),

    CONSTRAINT uq_integrity_rules_project_name UNIQUE (project_id, name),
    CONSTRAINT fk_integrity_rules_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE,
    -- RESTRICT: apagar uma fonte usada por regras é recusado, em vez de levar
    -- as regras junto sem ninguém perceber. A API devolve 409 com explicação.
    CONSTRAINT fk_integrity_rules_left_source
        FOREIGN KEY (left_source_id, project_id)
        REFERENCES data_sources (id, project_id) ON DELETE RESTRICT,
    CONSTRAINT fk_integrity_rules_right_source
        FOREIGN KEY (right_source_id, project_id)
        REFERENCES data_sources (id, project_id) ON DELETE RESTRICT
);

CREATE INDEX ix_integrity_rules_project ON integrity_rules (project_id);

-- O job da etapa 2.3 vai perguntar "quais regras ativas venceram?".
-- Índice parcial: só as ativas entram, e ficam ordenadas pelo próximo horário.
CREATE INDEX ix_integrity_rules_due ON integrity_rules (next_run_at) WHERE enabled;
