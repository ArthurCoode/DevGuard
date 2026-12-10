-- Fase 4: análise de mudanças (Pull Requests do GitHub).
--
-- O GitHub avisa a DevGuard por webhook a cada PR aberto, atualizado ou integrado.
-- A DevGuard calcula um risco por regras (sem IA) e liga a mudança aos incidentes
-- que aparecem pouco depois dela.

-- Uma integração por projeto, apontando para um repositório.
CREATE TABLE github_integrations (
    id                     UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id        UUID          NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    project_id             UUID          NOT NULL UNIQUE REFERENCES projects (id) ON DELETE CASCADE,
    -- "dono/repositorio", como o GitHub mostra em repository.full_name.
    repository             VARCHAR(200)  NOT NULL,
    -- Segredo do webhook (HMAC). Precisa ser lido de volta para validar a assinatura,
    -- então é cifrado (AES-GCM, SecretCipher), não guardado como hash.
    webhook_secret_cipher  TEXT          NOT NULL,
    -- Token opcional (somente leitura) para buscar a lista de arquivos de cada PR.
    -- Sem ele, o risco usa só os números do PR (linhas e quantidade de arquivos).
    access_token_cipher    TEXT,
    last_delivery_at       TIMESTAMPTZ,
    last_delivery_status   VARCHAR(30),
    created_by             UUID          REFERENCES users (id) ON DELETE SET NULL,
    created_at             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at             TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX ix_github_integrations_org ON github_integrations (organization_id);

CREATE TABLE pull_requests (
    id               UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID          NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    project_id       UUID          NOT NULL REFERENCES projects (id) ON DELETE CASCADE,
    repository       VARCHAR(200)  NOT NULL,
    number           INTEGER       NOT NULL,
    title            VARCHAR(500)  NOT NULL,
    author           VARCHAR(100),
    url              VARCHAR(500),
    base_branch      VARCHAR(255),
    head_branch      VARCHAR(255),
    head_sha         VARCHAR(64),
    state            VARCHAR(10)   NOT NULL
                     CONSTRAINT ck_pull_requests_state CHECK (state IN ('OPEN', 'CLOSED', 'MERGED')),
    draft            BOOLEAN       NOT NULL DEFAULT false,
    additions        INTEGER       NOT NULL DEFAULT 0,
    deletions        INTEGER       NOT NULL DEFAULT 0,
    changed_files    INTEGER       NOT NULL DEFAULT 0,
    -- [{"path": "...", "status": "modified", "additions": 1, "deletions": 0}] ou nulo se não foi buscada.
    files            JSONB,
    risk_score       SMALLINT      NOT NULL DEFAULT 0
                     CONSTRAINT ck_pull_requests_risk_score CHECK (risk_score BETWEEN 0 AND 100),
    risk_level       VARCHAR(10)   NOT NULL DEFAULT 'LOW'
                     CONSTRAINT ck_pull_requests_risk_level CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    -- [{"code": "...", "title": "...", "detail": "...", "points": 15}]
    risk_factors     JSONB         NOT NULL DEFAULT '[]',
    opened_at        TIMESTAMPTZ   NOT NULL,
    merged_at        TIMESTAMPTZ,
    closed_at        TIMESTAMPTZ,
    analyzed_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_pull_requests_number UNIQUE (project_id, repository, number)
);

-- Lista do projeto (mais recentes primeiro, com cursor) e "o que foi integrado antes do incidente".
CREATE INDEX ix_pull_requests_list ON pull_requests (project_id, opened_at DESC, id DESC);
CREATE INDEX ix_pull_requests_merged ON pull_requests (project_id, merged_at DESC) WHERE merged_at IS NOT NULL;

-- O GitHub pode reenviar a mesma entrega (botão "Redeliver" ou retentativa automática).
-- O id da entrega (X-GitHub-Delivery) garante que cada uma seja processada uma vez só.
CREATE TABLE github_deliveries (
    delivery_id  VARCHAR(100)  PRIMARY KEY,
    project_id   UUID          NOT NULL REFERENCES projects (id) ON DELETE CASCADE,
    event        VARCHAR(50)   NOT NULL,
    received_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX ix_github_deliveries_received ON github_deliveries (received_at);
