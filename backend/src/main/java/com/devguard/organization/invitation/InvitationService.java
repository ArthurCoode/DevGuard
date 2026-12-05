package com.devguard.organization.invitation;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.organization.Membership;
import com.devguard.organization.MembershipPolicy;
import com.devguard.organization.MembershipRepository;
import com.devguard.organization.Organization;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.OrganizationRepository;
import com.devguard.organization.Role;
import com.devguard.organization.dto.MemberDtos.CreatedInvitation;
import com.devguard.organization.dto.MemberDtos.InvitationView;
import com.devguard.organization.dto.MemberDtos.JoinedOrganization;
import com.devguard.shared.security.SecureTokens;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.ForbiddenException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import com.devguard.user.User;
import com.devguard.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class InvitationService {

    static final Duration INVITATION_TTL = Duration.ofDays(7);

    private final InvitationRepository invitationRepository;
    private final MembershipRepository membershipRepository;
    private final OrganizationRepository organizationRepository;
    private final UserRepository userRepository;
    private final OrganizationAccess access;
    private final AuditService auditService;

    public InvitationService(InvitationRepository invitationRepository, MembershipRepository membershipRepository,
                             OrganizationRepository organizationRepository, UserRepository userRepository,
                             OrganizationAccess access, AuditService auditService) {
        this.invitationRepository = invitationRepository;
        this.membershipRepository = membershipRepository;
        this.organizationRepository = organizationRepository;
        this.userRepository = userRepository;
        this.access = access;
        this.auditService = auditService;
    }

    @Transactional
    public CreatedInvitation invite(UUID organizationId, UUID actorId, String rawEmail, Role role, String ipAddress) {
        Membership actor = access.require(organizationId, actorId, Role.ADMIN);
        if (!MembershipPolicy.canGrant(actor.getRole(), role)) {
            throw new ForbiddenException("Seu papel (" + actor.getRole() + ") não permite convidar alguém como "
                    + role + ".");
        }

        String email = User.normalizeEmail(rawEmail);
        if (membershipRepository.existsByOrganizationAndEmail(organizationId, email)) {
            throw new ConflictException("Este e-mail já participa da organização.");
        }

        // Reconvidar substitui o convite anterior (ex.: o link se perdeu, ou o papel mudou).
        Instant now = Instant.now();
        List<Invitation> previous = invitationRepository
                .findAllByOrganizationIdAndEmailAndAcceptedAtIsNullAndRevokedAtIsNull(organizationId, email);
        previous.forEach(invitation -> invitation.revoke(now));

        // ATENÇÃO À ORDEM DO FLUSH. No flush, o Hibernate executa os INSERTs
        // ANTES dos UPDATEs — independentemente da ordem em que você escreveu o
        // código. Sem este flush, o INSERT do convite novo iria primeiro e
        // bateria no índice único parcial (ainda existiria o convite antigo
        // "em aberto"). Forçando o flush aqui, os UPDATEs de revogação vão antes.
        invitationRepository.flush();

        String token = SecureTokens.generate();
        Invitation invitation = invitationRepository.save(new Invitation(
                organizationId, email, role, SecureTokens.hash(token), actorId, now, INVITATION_TTL));

        auditService.record(new AuditEntry(organizationId, actorId, "invitation.created", "invitation",
                invitation.getId(), Map.of("email", email, "role", role.name()), ipAddress));
        return new CreatedInvitation(InvitationView.from(invitation), token);
    }

    @Transactional(readOnly = true)
    public List<InvitationView> listOpen(UUID organizationId, UUID actorId) {
        access.require(organizationId, actorId, Role.ADMIN);
        return invitationRepository
                .findAllByOrganizationIdAndAcceptedAtIsNullAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(
                        organizationId, Instant.now())
                .stream()
                .map(InvitationView::from)
                .toList();
    }

    @Transactional
    public void revoke(UUID organizationId, UUID actorId, UUID invitationId, String ipAddress) {
        access.require(organizationId, actorId, Role.ADMIN);
        Invitation invitation = invitationRepository.findByIdAndOrganizationId(invitationId, organizationId)
                .orElseThrow(() -> new NotFoundException("Convite não encontrado."));
        invitation.revoke(Instant.now());
        auditService.record(new AuditEntry(organizationId, actorId, "invitation.revoked", "invitation",
                invitationId, Map.of("email", invitation.getEmail()), ipAddress));
    }

    /**
     * Aceitar um convite. A pessoa precisa estar logada com o MESMO e-mail
     * para o qual o convite foi enviado. Sem essa checagem, qualquer um que
     * visse o link (num print, num chat encaminhado) entraria na empresa.
     */
    @Transactional
    public JoinedOrganization accept(UUID userId, String token, String ipAddress) {
        Instant now = Instant.now();
        Invitation invitation = invitationRepository.findByTokenHash(SecureTokens.hash(token))
                .filter(found -> found.isOpen(now))
                .orElseThrow(() -> new NotFoundException("Convite inválido, expirado ou já utilizado."));

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("Usuário não encontrado."));
        if (!user.getEmail().equals(invitation.getEmail())) {
            throw new ForbiddenException("Este convite foi enviado para outro e-mail. "
                    + "Entre com a conta do e-mail convidado para aceitá-lo.");
        }
        if (membershipRepository.findByOrganizationAndUser(invitation.getOrganizationId(), userId).isPresent()) {
            throw new ConflictException("Você já participa desta organização.");
        }

        Organization organization = organizationRepository.findById(invitation.getOrganizationId())
                .orElseThrow(() -> new NotFoundException("Organização não encontrada."));
        membershipRepository.save(new Membership(organization, user, invitation.getRole()));
        invitation.accept(userId, now);

        auditService.record(new AuditEntry(organization.getId(), userId, "invitation.accepted", "invitation",
                invitation.getId(), Map.of("role", invitation.getRole().name()), ipAddress));
        return new JoinedOrganization(organization.getId(), organization.getName(), organization.getSlug(),
                invitation.getRole());
    }
}
