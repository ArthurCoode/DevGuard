package com.devguard.organization.invitation;

import com.devguard.organization.dto.MemberDtos.AcceptInvitationRequest;
import com.devguard.organization.dto.MemberDtos.CreatedInvitation;
import com.devguard.organization.dto.MemberDtos.InvitationView;
import com.devguard.organization.dto.MemberDtos.InviteRequest;
import com.devguard.organization.dto.MemberDtos.JoinedOrganization;
import com.devguard.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Dois "lados" do convite:
 *  - administração, dentro da organização: /api/organizations/{id}/invitations
 *  - aceite, pelo convidado (que ainda não é membro): /api/invitations/accept
 */
@RestController
public class InvitationController {

    private final InvitationService invitationService;

    public InvitationController(InvitationService invitationService) {
        this.invitationService = invitationService;
    }

    @PostMapping("/api/organizations/{organizationId}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedInvitation invite(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                    @Valid @RequestBody InviteRequest request, HttpServletRequest http) {
        return invitationService.invite(organizationId, CurrentUser.id(jwt), request.email(), request.role(),
                http.getRemoteAddr());
    }

    @GetMapping("/api/organizations/{organizationId}/invitations")
    public List<InvitationView> listOpen(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId) {
        return invitationService.listOpen(organizationId, CurrentUser.id(jwt));
    }

    @DeleteMapping("/api/organizations/{organizationId}/invitations/{invitationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                       @PathVariable UUID invitationId, HttpServletRequest http) {
        invitationService.revoke(organizationId, CurrentUser.id(jwt), invitationId, http.getRemoteAddr());
    }

    @PostMapping("/api/invitations/accept")
    public JoinedOrganization accept(@AuthenticationPrincipal Jwt jwt,
                                     @Valid @RequestBody AcceptInvitationRequest request, HttpServletRequest http) {
        return invitationService.accept(CurrentUser.id(jwt), request.token(), http.getRemoteAddr());
    }
}
