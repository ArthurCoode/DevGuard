package com.devguard.organization.dto;

import com.devguard.organization.Membership;
import com.devguard.organization.Role;
import com.devguard.organization.invitation.Invitation;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** DTOs de membros e convites. */
public final class MemberDtos {

    private MemberDtos() {
    }

    public record ChangeRoleRequest(@NotNull Role role) {
    }

    public record InviteRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotNull Role role
    ) {
    }

    public record AcceptInvitationRequest(@NotBlank String token) {
    }

    public record MemberView(UUID userId, String name, String email, Role role, Instant joinedAt) {
        public static MemberView from(Membership membership) {
            var user = membership.getUser();
            return new MemberView(user.getId(), user.getName(), user.getEmail(),
                    membership.getRole(), membership.getCreatedAt());
        }
    }

    public record InvitationView(UUID id, String email, Role role, Instant createdAt, Instant expiresAt) {
        public static InvitationView from(Invitation invitation) {
            return new InvitationView(invitation.getId(), invitation.getEmail(), invitation.getRole(),
                    invitation.getCreatedAt(), invitation.getExpiresAt());
        }
    }

    /**
     * Resposta da criação do convite. O token aparece só AQUI, uma vez: o banco
     * guarda apenas o hash. Quem convida envia o link à pessoa convidada.
     * (Quando houver envio de e-mail, a própria API manda e o token sai daqui.)
     */
    public record CreatedInvitation(InvitationView invitation, String token) {
    }

    public record JoinedOrganization(UUID id, String name, String slug, Role role) {
    }
}
