-- Planos por organização. Os limites (quantos projetos, quantos membros) ficam no código
-- (enum Plan): mudar um limite não exige migration, só um deploy.
--
-- Sem gateway de pagamento por enquanto: a troca de plano é manual (ver README).
-- Organizações que já existem começam no FREE. Limite só impede criar coisa NOVA:
-- quem já passou dele não perde nada.

ALTER TABLE organizations
    ADD COLUMN plan VARCHAR(20) NOT NULL DEFAULT 'FREE'
        CONSTRAINT ck_organizations_plan CHECK (plan IN ('FREE', 'PRO', 'BUSINESS')),
    ADD COLUMN plan_changed_at TIMESTAMPTZ;
