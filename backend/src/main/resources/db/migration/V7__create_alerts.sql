-- =============================================================================
-- V7 — Alertas (spec 6.7)
--
-- REGRA de alerta: "avise se X acontecer no projeto" (configurada por ADMIN).
-- ALERTA: uma ocorrência dessa regra, com ciclo de vida OPEN -> RESOLVED.
-- =============================================================================

CREATE TABLE alert_rules (
    id                  UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id     UUID          NOT NULL,
    project_id          UUID          NOT NULL,
    name                VARCHAR(120)  NOT NULL,
    type                VARCHAR(30)   NOT NULL
        CHECK (type IN ('OPERATIONS_STALLED', 'FAILURE_SPIKE', 'REJECTED_EVENTS', 'NO_EVENTS')),
    -- Dispara quando a métrica é >= threshold na janela (para NO_EVENTS: quando é 0).
    threshold           INTEGER       NOT NULL CHECK (threshold >= 1),
    window_minutes      INTEGER       NOT NULL CHECK (window_minutes BETWEEN 1 AND 1440),
    enabled             BOOLEAN       NOT NULL DEFAULT TRUE,
    created_by_user_id  UUID          REFERENCES users (id) ON DELETE SET NULL,
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    last_evaluated_at   TIMESTAMPTZ,
    CONSTRAINT uq_alert_rules_project_name UNIQUE (project_id, name),
    CONSTRAINT fk_alert_rules_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE
);

CREATE TABLE alerts (
    id                UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id   UUID          NOT NULL,
    project_id        UUID          NOT NULL,
    rule_id           UUID          NOT NULL REFERENCES alert_rules (id) ON DELETE CASCADE,
    type              VARCHAR(30)   NOT NULL,
    status            VARCHAR(10)   NOT NULL CHECK (status IN ('OPEN', 'RESOLVED')),
    title             VARCHAR(300)  NOT NULL,
    details           JSONB         NOT NULL DEFAULT '{}'::jsonb,
    opened_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    last_seen_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    resolved_at       TIMESTAMPTZ,
    -- Quantas avaliações seguidas encontraram o problema ainda acontecendo.
    occurrence_count  INTEGER       NOT NULL DEFAULT 1,
    CONSTRAINT fk_alerts_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE
);

-- DEDUPLICAÇÃO. No máximo UM alerta aberto por regra. Enquanto o problema
-- continuar, o job atualiza o alerta existente em vez de criar outro — e
-- ninguém recebe 60 e-mails iguais numa hora ("tempestade de alertas").
-- Quando o problema some, o alerta é resolvido; se voltar, abre-se um novo.
CREATE UNIQUE INDEX ux_alerts_one_open_per_rule ON alerts (rule_id) WHERE status = 'OPEN';

CREATE INDEX ix_alerts_project_opened ON alerts (project_id, opened_at DESC);

-- -----------------------------------------------------------------------------
-- Preferência de notificação por e-mail, por pessoa e por organização
-- (spec 6.7: "o usuário deverá configurar quais alertas deseja receber").
-- Fica na membership porque a mesma pessoa pode querer e-mails de uma
-- empresa e não de outra.
-- -----------------------------------------------------------------------------
ALTER TABLE memberships ADD COLUMN email_alerts BOOLEAN NOT NULL DEFAULT TRUE;
