-- =============================================================================
-- V12 — Incidentes (Fase 3: Unified Intelligence)
--
-- Um INCIDENTE junta, num lugar só, os SINAIS de um mesmo problema:
--   - alertas da Fase 1 (pico de falhas, integração sem eventos...);
--   - achados da Fase 2 (divergências novas numa execução, verificação que falhou).
--
-- Sem isso, um único problema real ("o ERP caiu às 14h") aparece como um
-- alerta de "nenhum evento", outro de "operações paradas" e 300 divergências
-- de "pedido ausente no ERP" — três telas, três pessoas olhando a mesma coisa.
-- =============================================================================

-- Número "humano" por projeto: INC-1, INC-2... (UUID é ótimo para máquina,
-- péssimo para dizer numa call: "você viu o incidente 7c3f...?").
-- O contador fica no projeto e é incrementado com UPDATE ... RETURNING,
-- que é atômico: dois incidentes simultâneos nunca recebem o mesmo número.
ALTER TABLE projects ADD COLUMN incident_seq INTEGER NOT NULL DEFAULT 0;

CREATE TABLE incidents (
    id                   UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id      UUID          NOT NULL,
    project_id           UUID          NOT NULL,
    number               INTEGER       NOT NULL,
    title                VARCHAR(300)  NOT NULL,
    status               VARCHAR(15)   NOT NULL DEFAULT 'OPEN'
        CHECK (status IN ('OPEN', 'INVESTIGATING', 'MITIGATED', 'RESOLVED')),
    severity             VARCHAR(10)   NOT NULL
        CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    -- A gravidade sobe sozinha quando chega um sinal mais grave, até alguém
    -- ajustar à mão. Depois disso, a decisão humana vale (severity_locked).
    severity_locked      BOOLEAN       NOT NULL DEFAULT FALSE,
    assignee_user_id     UUID          REFERENCES users (id) ON DELETE SET NULL,
    opened_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    last_signal_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    signal_count         INTEGER       NOT NULL DEFAULT 0,
    -- Marcos do ciclo de vida: base para métricas como "tempo até resolver" (MTTR).
    acknowledged_at      TIMESTAMPTZ,
    mitigated_at         TIMESTAMPTZ,
    resolved_at          TIMESTAMPTZ,
    resolved_by_user_id  UUID          REFERENCES users (id) ON DELETE SET NULL,
    root_cause           TEXT,
    resolution_summary   TEXT,
    updated_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_incidents_project_number UNIQUE (project_id, number),
    CONSTRAINT fk_incidents_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE
);

CREATE INDEX ix_incidents_project_opened ON incidents (project_id, opened_at DESC, id DESC);
-- A correlação procura "o incidente ativo mais recente do projeto": só olha não resolvidos.
CREATE INDEX ix_incidents_project_active ON incidents (project_id, last_signal_at DESC) WHERE status <> 'RESOLVED';

-- -----------------------------------------------------------------------------
-- SINAIS: o que fez o incidente abrir ou crescer. Cada sinal aponta para a
-- origem (alerta OU execução de integridade). O texto é uma FOTO do momento:
-- se a regra for renomeada depois, o incidente continua contando a história
-- como ela aconteceu.
-- -----------------------------------------------------------------------------
CREATE TABLE incident_signals (
    id                  UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    incident_id         UUID          NOT NULL REFERENCES incidents (id) ON DELETE CASCADE,
    kind                VARCHAR(25)   NOT NULL
        CHECK (kind IN ('ALERT', 'DIVERGENCES', 'INTEGRITY_RUN_FAILED')),
    -- Alerta da Fase 1 (kind = ALERT).
    alert_id            UUID          REFERENCES alerts (id) ON DELETE SET NULL,
    alert_type          VARCHAR(30),
    -- Execução de integridade da Fase 2 (kind = DIVERGENCES ou INTEGRITY_RUN_FAILED).
    integrity_run_id    UUID          REFERENCES integrity_runs (id) ON DELETE SET NULL,
    integrity_rule_id   UUID          REFERENCES integrity_rules (id) ON DELETE SET NULL,
    divergence_count    INTEGER,
    -- Tipos de divergência encontrados (ex.: {MISSING_IN_RIGHT, VALUE_MISMATCH}): o diagnóstico usa.
    divergence_types    TEXT[],
    severity            VARCHAR(10)   NOT NULL
        CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    title               VARCHAR(300)  NOT NULL,
    occurred_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    -- O mesmo alerta nunca entra duas vezes no mesmo incidente.
    CONSTRAINT uq_incident_signals_alert UNIQUE (incident_id, alert_id)
);

CREATE INDEX ix_incident_signals_incident ON incident_signals (incident_id, occurred_at);
CREATE INDEX ix_incident_signals_alert ON incident_signals (alert_id) WHERE alert_id IS NOT NULL;
CREATE INDEX ix_incident_signals_rule ON incident_signals (integrity_rule_id) WHERE integrity_rule_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- LINHA DO TEMPO: tudo o que aconteceu com o incidente (máquina e pessoas).
-- actor_user_id NULL = a própria DevGuard.
-- -----------------------------------------------------------------------------
CREATE TABLE incident_events (
    id             UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    incident_id    UUID          NOT NULL REFERENCES incidents (id) ON DELETE CASCADE,
    actor_user_id  UUID          REFERENCES users (id) ON DELETE SET NULL,
    -- OPENED, SIGNAL_ATTACHED, SEVERITY_RAISED (máquina);
    -- STATUS_CHANGED, ASSIGNED, UNASSIGNED, SEVERITY_CHANGED, COMMENTED (pessoas)
    action         VARCHAR(30)   NOT NULL,
    from_status    VARCHAR(15),
    to_status      VARCHAR(15),
    note           TEXT,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX ix_incident_events_incident ON incident_events (incident_id, created_at);
