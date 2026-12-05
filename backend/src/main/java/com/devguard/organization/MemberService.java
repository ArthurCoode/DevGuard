package com.devguard.organization;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.organization.dto.MemberDtos.MemberView;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.ForbiddenException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Membros de uma organização: listar, mudar papel, remover e sair.
 *
 * Três camadas de regra, nesta ordem, em toda alteração:
 *  1. OrganizationAccess -> o autor participa da organização com papel suficiente?
 *  2. MembershipPolicy   -> o autor pode mexer NESTE membro e conceder ESTE papel?
 *  3. Invariante         -> a organização continua com pelo menos um OWNER?
 */
@Service
public class MemberService {

    private final MembershipRepository membershipRepository;
    private final OrganizationRepository organizationRepository;
    private final OrganizationAccess access;
    private final AuditService auditService;

    public MemberService(MembershipRepository membershipRepository, OrganizationRepository organizationRepository,
                         OrganizationAccess access, AuditService auditService) {
        this.membershipRepository = membershipRepository;
        this.organizationRepository = organizationRepository;
        this.access = access;
        this.auditService = auditService;
    }

    /** Todo membro pode ver quem mais participa da organização. */
    @Transactional(readOnly = true)
    public List<MemberView> list(UUID organizationId, UUID userId) {
        access.require(organizationId, userId, Role.VIEWER);
        return membershipRepository.findAllByOrganizationWithUser(organizationId).stream()
                .map(MemberView::from)
                .toList();
    }

    @Transactional
    public MemberView changeRole(UUID organizationId, UUID actorId, UUID targetUserId,
                                 Role newRole, String ipAddress) {
        Membership actor = access.require(organizationId, actorId, Role.ADMIN);
        lockOrganization(organizationId);
        Membership target = findMember(organizationId, targetUserId);

        Role previous = target.getRole();
        if (previous == newRole) {
            return MemberView.from(target); // nada a fazer — e nada a auditar
        }
        if (!MembershipPolicy.canManage(actor.getRole(), previous)
                || !MembershipPolicy.canGrant(actor.getRole(), newRole)) {
            throw new ForbiddenException("Seu papel (" + actor.getRole() + ") não permite alterar um "
                    + previous + " nem conceder o papel " + newRole + ".");
        }
        if (previous == Role.OWNER) {
            ensureAnotherOwnerRemains(organizationId);
        }

        target.changeRole(newRole);
        audit(organizationId, actorId, "member.role_changed", targetUserId,
                Map.of("from", previous.name(), "to", newRole.name()), ipAddress);
        return MemberView.from(target);
    }

    /**
     * Remove um membro. Se o autor remove a si mesmo, é "sair da organização":
     * qualquer papel pode sair (desde que não seja o último OWNER).
     *
     * Não é preciso encerrar sessões nem invalidar tokens: como o acesso é
     * conferido no banco a cada requisição, a pessoa perde o acesso na hora.
     */
    @Transactional
    public void remove(UUID organizationId, UUID actorId, UUID targetUserId, String ipAddress) {
        boolean leaving = actorId.equals(targetUserId);
        Membership actor = access.require(organizationId, actorId, leaving ? Role.VIEWER : Role.ADMIN);
        lockOrganization(organizationId);
        Membership target = leaving ? actor : findMember(organizationId, targetUserId);

        if (!leaving && !MembershipPolicy.canManage(actor.getRole(), target.getRole())) {
            throw new ForbiddenException("Seu papel (" + actor.getRole() + ") não permite remover um "
                    + target.getRole() + ".");
        }
        if (target.getRole() == Role.OWNER) {
            ensureAnotherOwnerRemains(organizationId);
        }

        membershipRepository.delete(target);
        audit(organizationId, actorId, leaving ? "member.left" : "member.removed", targetUserId,
                Map.of("role", target.getRole().name()), ipAddress);
    }

    private void lockOrganization(UUID organizationId) {
        organizationRepository.findByIdForUpdate(organizationId)
                .orElseThrow(() -> new NotFoundException("Organização não encontrada."));
    }

    private Membership findMember(UUID organizationId, UUID userId) {
        return membershipRepository.findByOrganizationAndUser(organizationId, userId)
                .orElseThrow(() -> new NotFoundException("Membro não encontrado."));
    }

    /** Invariante: uma organização sem OWNER ficaria sem ninguém com controle total. */
    private void ensureAnotherOwnerRemains(UUID organizationId) {
        if (membershipRepository.countByOrganizationAndRole(organizationId, Role.OWNER) <= 1) {
            throw new ConflictException("A organização precisa ter pelo menos um OWNER. "
                    + "Promova outro membro a OWNER antes de fazer esta alteração.");
        }
    }

    private void audit(UUID organizationId, UUID actorId, String action, UUID targetUserId,
                       Map<String, Object> metadata, String ipAddress) {
        auditService.record(new AuditEntry(organizationId, actorId, action, "user", targetUserId,
                metadata, ipAddress));
    }
}
