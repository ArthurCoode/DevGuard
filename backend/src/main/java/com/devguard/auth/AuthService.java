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

    /**
     * Hash de uma senha qualquer, calculado uma vez. Usado quando o e-mail não
     * existe: comparamos a senha com ele mesmo assim, para que a resposta demore
     * o mesmo tempo que um login com e-mail válido. Sem isso, medir o tempo de
     * resposta revelaria quais e-mails estão cadastrados.
     */
    private final String dummyPasswordHash;

    // Injeção por construtor: as dependências ficam explícitas, os campos podem
    // ser final e a classe é fácil de testar (basta passar mocks no construtor).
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

    /**
     * Cadastro (spec 3.1): cria usuário + organização + vínculo OWNER + sessão.
     *
     * @Transactional garante "tudo ou nada": se qualquer passo falhar, o banco
     * desfaz os anteriores. Nunca sobra um usuário sem organização, nem uma
     * organização sem dono.
     */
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

        // saveAndFlush (e não save): força o Hibernate a enviar AGORA os INSERTs
        // pendentes de user, organization e membership. Sem isso, eles ficam
        // guardados na memória até o commit, e o INSERT da auditoria logo abaixo
        // (feito via JDBC, fora do Hibernate) referenciaria linhas que o banco
        // ainda não conhece -> violação de chave estrangeira.
        membershipRepository.saveAndFlush(new Membership(organization, user, Role.OWNER));

        auditService.record(new AuditEntry(
                organization.getId(), user.getId(), "user.registered",
                "user", user.getId(), Map.of("organizationSlug", organization.getSlug()), ipAddress));

        return startSession(user, ipAddress, userAgent);
    }

    /**
     * Login. A ordem das verificações importa:
     * 1. bloqueio por excesso de tentativas (antes de gastar CPU com BCrypt);
     * 2. verificação da senha;
     * 3. registro do resultado no contador e na auditoria.
     *
     * noRollbackFor: por padrão, uma exceção desfaz tudo o que a transação
     * gravou. Aqui as exceções de falha e de bloqueio NÃO devem desfazer o
     * registro de auditoria — ele é justamente o que queremos guardar.
     */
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

    /** Troca um refresh token válido por um novo par de tokens. */
    public AuthResponse refresh(String refreshToken, String ipAddress) {
        IssuedSession issued = sessionService.rotate(refreshToken, ipAddress);
        User user = userRepository.findById(issued.session().getUserId())
                .orElseThrow(InvalidRefreshTokenException::new);
        return tokenService.issueFor(user, issued.session().getId(), issued.refreshToken());
    }

    /** Logout: encerra a sessão do token usado na requisição. */
    public void logout(UUID userId, UUID sessionId, String ipAddress) {
        sessionService.revoke(sessionId, userId, "logout", ipAddress);
    }

    private AuthResponse startSession(User user, String ipAddress, String userAgent) {
        IssuedSession issued = sessionService.create(user.getId(), userAgent, ipAddress);
        return tokenService.issueFor(user, issued.session().getId(), issued.refreshToken());
    }
}
