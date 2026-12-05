-- =============================================================================
-- V3 — Convites para participar de uma organização
--
-- Fluxo: um ADMIN convida um e-mail com um papel -> a API gera um token
-- (guardado aqui só como hash) -> a pessoa, logada com AQUELE e-mail, aceita
-- -> vira membro. Enquanto não houver envio de e-mail, quem convida
-- compartilha o link manualmente.
-- =============================================================================

CREATE TABLE invitations (
    id                   UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id      UUID         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    email                VARCHAR(254) NOT NULL,
    role                 VARCHAR(20)  NOT NULL
                         CHECK (role IN ('OWNER', 'ADMIN', 'DEVELOPER', 'VIEWER')),
    token_hash           VARCHAR(64)  NOT NULL UNIQUE,
    invited_by_user_id   UUID         REFERENCES users (id) ON DELETE SET NULL,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at           TIMESTAMPTZ  NOT NULL,
    accepted_at          TIMESTAMPTZ,
    accepted_by_user_id  UUID         REFERENCES users (id) ON DELETE SET NULL,
    revoked_at           TIMESTAMPTZ
);

-- ÍNDICE ÚNICO PARCIAL: só pode existir UM convite em aberto por e-mail em
-- cada organização. O "WHERE" faz a regra valer apenas para as linhas em
-- aberto — convites aceitos ou revogados continuam no histórico sem conflitar.
-- Um índice único comum (organization_id, email) impediria reconvidar alguém
-- que já recebeu um convite no passado.
CREATE UNIQUE INDEX ux_invitations_open_per_email
    ON invitations (organization_id, email)
    WHERE accepted_at IS NULL AND revoked_at IS NULL;

CREATE INDEX ix_invitations_organization ON invitations (organization_id);
