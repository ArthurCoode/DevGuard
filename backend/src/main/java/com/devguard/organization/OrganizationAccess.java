package com.devguard.organization;

import com.devguard.shared.web.ApiExceptions.ForbiddenException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * O "porteiro" de cada organização. Todo serviço que toca dados de uma
 * organização chama require() ANTES de qualquer outra coisa.
 *
 * A spec (3.4) diz que as permissões devem ser verificadas nas operações,
 * e não apenas na interface. Esconder um botão no frontend não protege nada:
 * qualquer pessoa pode chamar a API direto. A verificação de verdade é esta.
 *
 * Por que 404 e não 403 para quem não é membro? Um 403 diria "essa organização
 * existe, mas você não pode entrar". Com 404, quem não é membro não consegue
 * nem confirmar que aquele id existe. O 403 fica para membros cujo papel é
 * insuficiente — eles já sabem que a organização existe.
 *
 * Alternativa comum: anotações como @PreAuthorize("@access.check(...)").
 * Preferimos uma chamada explícita no serviço: fica visível na leitura do
 * código, funciona igual em qualquer ponto de entrada (HTTP, jobs, filas)
 * e é fácil de testar.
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
