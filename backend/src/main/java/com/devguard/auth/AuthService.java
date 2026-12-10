package com.devguard.auth;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.auth.AuthExceptions.EmailAlreadyInUseException;
import com.devguard.auth.AuthExceptions.InvalidCredentialsException;
import com.devguard.auth.AuthExceptions.InvalidRefreshTokenException;
import com.devguard.auth.AuthExceptions.TooManyLoginAttemptsException;
import com.devguard.auth.SessionService.IssuedSession;
import com.devguard.auth.dto.AuthResponse;
import com.devguard.auth.dto.LoginRequest;
import com.devguard.auth.dto.RegisterRequest;
import com.devguard.organization.Membership;
import com.devguard.organization.MembershipRepository;
import com.devguard.organization.Organization;
import com.devguard.organization.OrganizationRepository;
import com.devguard.organization.Role;
import com.devguard.organization.SlugGenerator;
import com.devguard.user.User;
import com.devguard.user.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final MembershipRepository membershipRepository;
    private final SlugGenerator slugGenerator;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final SessionService sessionService;
    private final LoginAttemptService loginAttemptService;
    private final AuditService auditService;

    /** Comparado quando o e-mail não existe: a resposta demora o mesmo e não revela quais e-mails têm conta. */
    private final String dummyPasswordHash;

    public AuthService(UserRepository userRepository,
                       OrganizationRepository organizationRepository,
                       MembershipRepository membershipRepository,
                       SlugGenerator slugGenerator,
                       PasswordEncoder passwordEncoder,
                       TokenService tokenService,
                       SessionService sessionService,
                       LoginAttemptService loginAttemptService,
                       AuditService auditService) {
        this.userRepository = userRepository;
        this.organizationRepository = organizationRepository;
        this.membershipRepository = membershipRepository;
        this.slugGenerator = slugGenerator;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.sessionService = sessionService;
        this.loginAttemptService = loginAttemptService;
        this.auditService = auditService;
        this.dummyPasswordHash = passwordEncoder.encode("devguard-timing-protection");
    }

    @Transactional
    public AuthResponse register(RegisterRequest request, String ipAddress, String userAgent) {
        String email = User.normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new EmailAlreadyInUseException();
        }

        User user = userRepository.save(
                new User(request.name(), email, passwordEncoder.encode(request.password())));

        Organization organization = organizationRepository.save(
                new Organization(request.organizationName(),
                        slugGenerator.uniqueOrganizationSlug(request.organizationName())));

        // saveAndFlush: a auditoria abaixo é JDBC (fora do Hibernate) e precisa destas linhas já no banco (chave estrangeira).
        membershipRepository.saveAndFlush(new Membership(organization, user, Role.OWNER));

        auditService.record(new AuditEntry(
                organization.getId(), user.getId(), "user.registered",
                "user", user.getId(), Map.of("organizationSlug", organization.getSlug()), ipAddress));

        return startSession(user, ipAddress, userAgent);
    }

    /** O bloqueio é checado antes do BCrypt. noRollbackFor: falha de login não pode desfazer o registro de auditoria. */
    @Transactional(noRollbackFor = {InvalidCredentialsException.class, TooManyLoginAttemptsException.class})
    public AuthResponse login(LoginRequest request, String ipAddress, String userAgent) {
        String email = User.normalizeEmail(request.email());

        if (loginAttemptService.isBlocked(email)) {
            auditService.record(new AuditEntry(
                    null, null, "auth.login.blocked", null, null, Map.of("email", email), ipAddress));
            throw new TooManyLoginAttemptsException();
        }

        Optional<User> user = userRepository.findByEmail(email);
        String hashToCheck = user.map(User::getPasswordHash).orElse(dummyPasswordHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hashToCheck);

        if (user.isEmpty() || !passwordMatches) {
            loginAttemptService.recordFailure(email);
            auditService.record(new AuditEntry(
                    null, user.map(User::getId).orElse(null), "auth.login.failed",
                    null, null, Map.of("email", email), ipAddress));
            throw new InvalidCredentialsException();
        }

        loginAttemptService.recordSuccess(email);
        auditService.record(new AuditEntry(
                null, user.get().getId(), "auth.login.succeeded", "user", user.get().getId(), Map.of(), ipAddress));

        return startSession(user.get(), ipAddress, userAgent);
    }

    public AuthResponse refresh(String refreshToken, String ipAddress) {
        IssuedSession issued = sessionService.rotate(refreshToken, ipAddress);
        User user = userRepository.findById(issued.session().getUserId())
                .orElseThrow(InvalidRefreshTokenException::new);
        return tokenService.issueFor(user, issued.session().getId(), issued.refreshToken());
    }

    public void logout(UUID userId, UUID sessionId, String ipAddress) {
        sessionService.revoke(sessionId, userId, "logout", ipAddress);
    }

    private AuthResponse startSession(User user, String ipAddress, String userAgent) {
        IssuedSession issued = sessionService.create(user.getId(), userAgent, ipAddress);
        return tokenService.issueFor(user, issued.session().getId(), issued.refreshToken());
    }
}
