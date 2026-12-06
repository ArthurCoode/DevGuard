-- =============================================================================
-- V10 — Execuções das regras (spec 7.5) e divergências (spec 7.6 e 7.7).
-- =============================================================================

-- -----------------------------------------------------------------------------
-- Uma linha por execução de regra: quando, o que leu, o que achou, se falhou.
-- -----------------------------------------------------------------------------
CREATE TABLE integrity_runs (
    id                    UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id       UUID          NOT NULL,
    project_id            UUID          NOT NULL,
    rule_id               UUID          NOT NULL REFERENCES integrity_rules (id) ON DELETE CASCADE,
    trigger               VARCHAR(20)   NOT NULL CHECK (trigger IN ('SCHEDULED', 'MANUAL')),
    triggered_by_user_id  UUID          REFERENCES users (id) ON DELETE SET NULL,
    status                VARCHAR(20)   NOT NULL CHECK (status IN ('RUNNING', 'SUCCEEDED', 'FAILED')),

    -- "Fontes consultadas" (spec 7.5): foto do momento. Se a regra mudar
    -- depois, o histórico continua dizendo o que FOI consultado.
    left_source_label     VARCHAR(400)  NOT NULL,
    right_source_label    VARCHAR(400)  NOT NULL,

    started_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    finished_at           TIMESTAMPTZ,
    left_rows             INTEGER,
    right_rows            INTEGER,
    analyzed              INTEGER,      -- chaves distintas analisadas
    valid                 INTEGER,      -- chaves sem divergência
    skipped               INTEGER,      -- linhas com chave vazia
    divergences           INTEGER,      -- divergências encontradas nesta execução
    new_divergences       INTEGER,      -- ... das quais são novas
    reappeared            INTEGER,      -- ... que tinham sumido e voltaram
    cleared               INTEGER,      -- divergências antigas que NÃO apareceram mais
    truncated             BOOLEAN       NOT NULL DEFAULT FALSE,
    error                 VARCHAR(1000),

    CONSTRAINT fk_integrity_runs_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE
);

CREATE INDEX ix_integrity_runs_rule_started ON integrity_runs (rule_id, started_at DESC);

-- No máximo UMA execução em andamento por regra: se o job e um clique em
-- "executar agora" chegarem juntos, o segundo INSERT falha (e vira 409).
CREATE UNIQUE INDEX ux_integrity_runs_one_running ON integrity_runs (rule_id) WHERE status = 'RUNNING';

-- -----------------------------------------------------------------------------
-- Divergências: UM registro por problema, não um por execução.
--
-- fingerprint = hash(tipo + chave + campo). A mesma divergência achada a cada
-- hora atualiza last_seen_at/occurrence_count, em vez de criar 24 linhas/dia.
-- Os VALORES não entram no fingerprint: se o valor errado mudar de R$ 45 para
-- R$ 46, continua sendo o mesmo problema ("o valor do pedido 1002 não bate").
-- -----------------------------------------------------------------------------
CREATE TABLE divergences (
    id                 UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id    UUID           NOT NULL,
    project_id         UUID           NOT NULL,
    rule_id            UUID           NOT NULL REFERENCES integrity_rules (id) ON DELETE CASCADE,
    fingerprint        VARCHAR(64)    NOT NULL,

    type               VARCHAR(30)    NOT NULL CHECK (type IN ('MISSING_IN_RIGHT', 'MISSING_IN_LEFT', 'DUPLICATE',
                                                             'VALUE_MISMATCH', 'STATUS_MISMATCH', 'TIME_MISMATCH')),
    severity           VARCHAR(10)    NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    record_key         VARCHAR(500)   NOT NULL,   -- "registro de origem" (spec 7.7)
    field              VARCHAR(300),
    left_value         TEXT,                      -- "valor encontrado em cada fonte"
    right_value        TEXT,
    message            VARCHAR(1000)  NOT NULL,

    -- Status da spec 7.7: Nova, Em investigação, Reconhecida, Resolvida, Ignorada.
    status             VARCHAR(20)    NOT NULL DEFAULT 'NEW'
                       CHECK (status IN ('NEW', 'INVESTIGATING', 'ACKNOWLEDGED', 'RESOLVED', 'IGNORED')),
    assignee_user_id   UUID           REFERENCES users (id) ON DELETE SET NULL,

    -- Presença: a divergência apareceu na ÚLTIMA execução? Sumir não muda o
    -- status sozinho (resolver é decisão humana, com histórico — spec 7.8);
    -- só marca still_present = false para a tela mostrar "não encontrada mais".
    still_present      BOOLEAN        NOT NULL DEFAULT TRUE,
    first_seen_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),   -- "data da identificação"
    last_seen_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    cleared_at         TIMESTAMPTZ,
    occurrence_count   INTEGER        NOT NULL DEFAULT 1,
    last_run_id        UUID           REFERENCES integrity_runs (id) ON DELETE SET NULL,

    resolution_note    VARCHAR(2000),
    updated_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),

    CONSTRAINT uq_divergences_rule_fingerprint UNIQUE (rule_id, fingerprint),
    CONSTRAINT fk_divergences_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE
);

-- A tela principal: "divergências deste projeto, as mais recentes primeiro".
CREATE INDEX ix_divergences_project_seen ON divergences (project_id, last_seen_at DESC, id DESC);
CREATE INDEX ix_divergences_project_status ON divergences (project_id, status);

-- -----------------------------------------------------------------------------
-- Histórico de atividades (spec 7.7 e 7.8): tudo que aconteceu com cada
-- divergência — detectada, sumiu, voltou, mudou de status, foi atribuída.
-- actor_user_id NULL = a própria DevGuard (o motor de verificação).
-- -----------------------------------------------------------------------------
CREATE TABLE divergence_events (
    id               UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    divergence_id    UUID           NOT NULL REFERENCES divergences (id) ON DELETE CASCADE,
    actor_user_id    UUID           REFERENCES users (id) ON DELETE SET NULL,
    action           VARCHAR(30)    NOT NULL,
    from_status      VARCHAR(20),
    to_status        VARCHAR(20),
    note             VARCHAR(2000),
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT now()
);

CREATE INDEX ix_divergence_events_divergence ON divergence_events (divergence_id, created_at);
