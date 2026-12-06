-- =============================================================================
-- V11 — Gestão de divergências (spec 7.7 e 7.8): resolução com responsável e
-- data, filtros por responsável e severidade.
-- =============================================================================

-- Quem resolveu (ou ignorou) e quando. resolution_note já existe desde a V10.
-- O histórico completo fica em divergence_events; estas colunas são o "estado
-- atual", para a lista mostrar sem precisar ler o histórico.
ALTER TABLE divergences
    ADD COLUMN resolved_at          TIMESTAMPTZ,
    ADD COLUMN resolved_by_user_id  UUID REFERENCES users (id) ON DELETE SET NULL;

-- "Minhas divergências" e "sem responsável" são filtros do dia a dia.
CREATE INDEX ix_divergences_project_assignee ON divergences (project_id, assignee_user_id);

-- O histórico também guarda MUDANÇA DE GRAVIDADE e comentários.
-- (action é texto livre na V10; aqui só documentamos os valores usados.)
COMMENT ON COLUMN divergence_events.action IS
    'DETECTED, CLEARED, REAPPEARED (motor); STATUS_CHANGED, ASSIGNED, UNASSIGNED, SEVERITY_CHANGED, COMMENTED (pessoas)';
