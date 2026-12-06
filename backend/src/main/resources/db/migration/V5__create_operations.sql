-- =============================================================================
-- V5 — Operações (spec 6.3 e 6.4)
--
-- Uma OPERAÇÃO é o conjunto de eventos com o mesmo correlation_id dentro de
-- um projeto. Exemplo: uma venda gera order.created -> payment.requested ->
-- payment.approved -> erp.invoice.created -> inventory.reserved.
--
-- POR QUE UMA TABELA SÓ PARA ISSO, se dá para calcular a partir dos eventos?
-- Para listar "operações com falha nas últimas 24h" calculando na hora, o
-- banco teria que agrupar MILHÕES de eventos a cada consulta. Aqui mantemos
-- um RESUMO por operação, atualizado a cada evento novo: a listagem vira uma
-- leitura simples de uma tabela pequena. É uma "visão materializada" mantida
-- pela aplicação. O custo é uma escrita extra por evento.
-- =============================================================================

CREATE TABLE operations (
    id                 UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id    UUID          NOT NULL,
    project_id         UUID          NOT NULL,
    environment_id     UUID          NOT NULL,
    correlation_id     VARCHAR(200)  NOT NULL,

    first_event_at     TIMESTAMPTZ   NOT NULL,   -- occurred_at do primeiro evento
    last_event_at      TIMESTAMPTZ   NOT NULL,   -- occurred_at do evento mais recente
    event_count        INTEGER       NOT NULL,
    failure_count      INTEGER       NOT NULL,
    last_event_name    VARCHAR(200)  NOT NULL,   -- "onde a operação está" (ou parou)
    last_event_source  VARCHAR(120)  NOT NULL,
    updated_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT uq_operations_project_correlation UNIQUE (project_id, correlation_id),
    CONSTRAINT fk_operations_project
        FOREIGN KEY (project_id, organization_id)
        REFERENCES projects (id, organization_id) ON DELETE CASCADE,
    CONSTRAINT fk_operations_environment
        FOREIGN KEY (environment_id, project_id)
        REFERENCES environments (id, project_id) ON DELETE CASCADE
);

-- Listagem padrão: operações mais recentes primeiro.
CREATE INDEX ix_operations_project_last_event ON operations (project_id, last_event_at DESC, id DESC);

-- "Operações com falha": índice parcial, só com as que falharam.
CREATE INDEX ix_operations_project_failed ON operations (project_id, last_event_at DESC, id DESC)
    WHERE failure_count > 0;

-- -----------------------------------------------------------------------------
-- BACKFILL: eventos recebidos antes desta migration ainda não têm operação.
-- Uma migration pode (e às vezes deve) migrar DADOS, não só estrutura.
-- DISTINCT ON pega, por operação, a linha do evento mais recente — de onde
-- vêm o nome e a origem do "último evento".
-- -----------------------------------------------------------------------------
INSERT INTO operations (organization_id, project_id, environment_id, correlation_id,
                        first_event_at, last_event_at, event_count, failure_count,
                        last_event_name, last_event_source)
SELECT DISTINCT ON (e.project_id, e.correlation_id)
       e.organization_id,
       e.project_id,
       e.environment_id,
       e.correlation_id,
       min(e.occurred_at) OVER w,
       max(e.occurred_at) OVER w,
       count(*) OVER w,
       count(*) FILTER (WHERE e.status = 'FAILURE') OVER w,
       e.name,
       e.source
FROM events e
WHERE e.correlation_id IS NOT NULL
WINDOW w AS (PARTITION BY e.project_id, e.correlation_id)
ORDER BY e.project_id, e.correlation_id, e.occurred_at DESC, e.received_at DESC;
