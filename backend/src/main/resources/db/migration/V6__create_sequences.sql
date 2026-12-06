-- =============================================================================
-- V6 — Sequências esperadas (spec 6.5: eventos ausentes e atrasados)
--
-- Uma SEQUÊNCIA descreve o caminho que uma operação deveria percorrer, com
-- prazos contados a partir do primeiro evento (o "gatilho"). Exemplo "Venda":
--   1. order.created          (gatilho, prazo 0)
--   2. payment.approved       em até 120 s
--   3. erp.invoice.created    em até 300 s
-- Um job periódico compara cada operação com a sua sequência.
-- =============================================================================

CREATE TABLE sequences (
    id               UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID          NOT NULL,
    project_id       UUID          NOT NULL,
    name             VARCHAR(120)  NOT NULL,
    -- Nome do evento da 1ª etapa (redundante com sequence_steps, de propósito):
    -- é por ele que uma operação é associada à sequência, e a constraint
    -- abaixo garante que essa associação nunca é ambígua.
    trigger_event    VARCHAR(200)  NOT NULL,
    enabled          BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_sequences_project_name UNIQUE (project_id, name),
    CONSTRAINT uq_sequences_project_trigger UNIQUE (project_id, trigger_event),
    CONSTRAINT fk_sequences_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE
);

CREATE TABLE sequence_steps (
    id                 UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    sequence_id        UUID          NOT NULL REFERENCES sequences (id) ON DELETE CASCADE,
    position           INTEGER       NOT NULL CHECK (position >= 1),
    event_name         VARCHAR(200)  NOT NULL,
    max_delay_seconds  INTEGER       NOT NULL CHECK (max_delay_seconds BETWEEN 0 AND 604800),

    -- DEFERRABLE INITIALLY DEFERRED: a unicidade é conferida no COMMIT, não a
    -- cada comando. Motivo: ao editar uma sequência, o Hibernate apaga as
    -- etapas antigas e insere as novas — mas no flush ele executa INSERTs
    -- ANTES de DELETEs. Com a checagem imediata, a nova etapa "posição 1"
    -- colidiria com a antiga "posição 1" que ainda não foi apagada. Com a
    -- checagem adiada, só o estado FINAL da transação precisa ser válido.
    CONSTRAINT uq_sequence_steps_position UNIQUE (sequence_id, position) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT uq_sequence_steps_event UNIQUE (sequence_id, event_name) DEFERRABLE INITIALLY DEFERRED
);

-- -----------------------------------------------------------------------------
-- Resultado da avaliação, guardado na própria operação.
-- -----------------------------------------------------------------------------
ALTER TABLE operations
    ADD COLUMN sequence_id       UUID         REFERENCES sequences (id) ON DELETE SET NULL,
    ADD COLUMN sequence_status   VARCHAR(20)
        CHECK (sequence_status IN ('IN_PROGRESS', 'COMPLETED', 'COMPLETED_LATE', 'STALLED')),
    ADD COLUMN missing_step      VARCHAR(200),   -- 1ª etapa que não chegou no prazo
    ADD COLUMN late_steps        JSONB,          -- etapas que chegaram, mas depois do prazo
    ADD COLUMN next_deadline_at  TIMESTAMPTZ,    -- próximo prazo a vencer (operações em andamento)
    ADD COLUMN evaluated_at      TIMESTAMPTZ;    -- última avaliação do job

-- O job procura operações "a reavaliar". Este índice parcial cobre o caso
-- mais frequente: em andamento com prazo vencendo.
CREATE INDEX ix_operations_deadline ON operations (next_deadline_at)
    WHERE sequence_status = 'IN_PROGRESS';

-- Filtro da listagem: "operações paradas deste projeto".
CREATE INDEX ix_operations_project_sequence_status ON operations (project_id, sequence_status, last_event_at DESC);
