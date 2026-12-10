package com.devguard.organization;

import com.devguard.shared.web.ApiExceptions.ForbiddenException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Chamado por todo serviço antes de tocar dados de uma organização: esconder botão no frontend não protege nada.
 * 404 (e não 403) para quem não é membro: não confirma que a organização existe.
 * Chamada explícita em vez de @PreAuthorize: visível no código e igual em qualquer ponto de entrada (HTTP, jobs).
 */
@Component
public class OrganizationAccess {

    private final MembershipRepository membershipRepository;

    public OrganizationAccess(MembershipRepository membershipRepository) {
        this.membershipRepository = membershipRepository;
    }

    public Membership require(UUID organizationId, UUID userId, Role minimum) {
        Membership membership = membershipRepository.findByOrganizationAndUser(organizationId, userId)
                .orElseThrow(() -> new NotFoundException("Organização não encontrada."));

        if (!membership.getRole().isAtLeast(minimum)) {
            throw new ForbiddenException(
                    "Seu papel nesta organização (" + membership.getRole() + ") não permite esta ação. "
                            + "É necessário ser pelo menos " + minimum + ".");
        }
        return membership;
    }
}
