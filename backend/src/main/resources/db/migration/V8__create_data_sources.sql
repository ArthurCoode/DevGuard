-- =============================================================================
-- V8 — Fontes de dados (spec 7.2): de onde a Data Integrity lê os registros
-- que vai comparar. Nesta etapa: PostgreSQL e importação de CSV.
-- =============================================================================

CREATE TABLE data_sources (
    id                   UUID          PRIMARY KEY,   -- gerado na aplicação (ver IntegritySource)
    organization_id      UUID          NOT NULL,
    project_id           UUID          NOT NULL,
    environment_id       UUID          NOT NULL,
    name                 VARCHAR(120)  NOT NULL,
    type                 VARCHAR(20)   NOT NULL CHECK (type IN ('POSTGRESQL', 'CSV')),
    status               VARCHAR(20)   NOT NULL CHECK (status IN ('UNTESTED', 'CONNECTED', 'FAILED', 'READY')),
    -- "Responsável" (spec 7.2): quem responde pela conexão. Sai junto se a pessoa sair da empresa.
    owner_user_id        UUID          REFERENCES users (id) ON DELETE SET NULL,

    -- PostgreSQL (nulos para CSV)
    host                 VARCHAR(255),
    port                 INTEGER       CHECK (port BETWEEN 1 AND 65535),
    database_name        VARCHAR(120),
    username             VARCHAR(120),
    ssl_mode             VARCHAR(20)   CHECK (ssl_mode IN ('disable', 'prefer', 'require')),
    -- A senha NUNCA fica em texto puro: AES-256-GCM, formato "v1:<base64>".
    -- O "v1" permite trocar o algoritmo ou a chave no futuro sem quebrar as antigas.
    password_ciphertext  TEXT,
    password_updated_at  TIMESTAMPTZ,

    -- CSV (nulos para PostgreSQL)
    file_name            VARCHAR(255),
    columns              JSONB,                      -- ["pedido_id", "valor_total", ...]
    row_count            INTEGER,

    last_tested_at       TIMESTAMPTZ,
    last_test_error      VARCHAR(500),
    last_used_at         TIMESTAMPTZ,
    created_by_user_id   UUID          REFERENCES users (id) ON DELETE SET NULL,
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT uq_data_sources_project_name UNIQUE (project_id, name),
    CONSTRAINT fk_data_sources_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE,
    CONSTRAINT fk_data_sources_environment
        FOREIGN KEY (environment_id, project_id)
        REFERENCES environments (id, project_id) ON DELETE CASCADE,
    -- Uma fonte PostgreSQL sempre tem os dados de conexão completos.
    CONSTRAINT ck_data_sources_postgres_fields CHECK (
        type <> 'POSTGRESQL'
        OR (host IS NOT NULL AND port IS NOT NULL AND database_name IS NOT NULL
            AND username IS NOT NULL AND ssl_mode IS NOT NULL AND password_ciphertext IS NOT NULL)
    )
);

CREATE INDEX ix_data_sources_project ON data_sources (project_id);

-- -----------------------------------------------------------------------------
-- Linhas de um CSV importado. Uma linha = um objeto JSON {"coluna": "valor"}.
-- Guardamos como texto (sem converter tipos): é a regra de comparação que vai
-- dizer se "199,90" é número, data ou texto. O dado original fica intacto.
-- -----------------------------------------------------------------------------
CREATE TABLE csv_rows (
    source_id   UUID     NOT NULL REFERENCES data_sources (id) ON DELETE CASCADE,
    row_number  INTEGER  NOT NULL,
    data        JSONB    NOT NULL,
    PRIMARY KEY (source_id, row_number)
);
