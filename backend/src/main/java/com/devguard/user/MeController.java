package com.devguard.user;

import com.devguard.organization.Membership;
import com.devguard.organization.MembershipRepository;
import com.devguard.organization.Role;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/me")
public class MeController {

    private final UserRepository userRepository;
    private final MembershipRepository membershipRepository;

    public MeController(UserRepository userRepository, MembershipRepository membershipRepository) {
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public MeResponse me(@AuthenticationPrincipal Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject());

        // O usuário pode ter sido removido depois que o token foi emitido.
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));

        List<OrganizationMembership> organizations = membershipRepository
                .findAllByUserIdWithOrganization(userId).stream()
                .map(OrganizationMembership::from)
                .toList();

        return new MeResponse(user.getId(), user.getName(), user.getEmail(), user.isEmailVerified(), organizations);
    }

    /** Nunca a entidade User: ela tem o passwordHash, e qualquer campo novo vazaria na API. */
    public record MeResponse(UUID id, String name, String email, boolean emailVerified,
                             List<OrganizationMembership> organizations) {
    }

    public record OrganizationMembership(UUID id, String name, String slug, Role role) {
        static OrganizationMembership from(Membership membership) {
            var org = membership.getOrganization();
            return new OrganizationMembership(org.getId(), org.getName(), org.getSlug(), membership.getRole());
        }
    }
}
