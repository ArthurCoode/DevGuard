package com.devguard.auth.account;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.auth.LoginAttemptService;
import com.devguard.auth.SessionService;
import com.devguard.shared.security.SecureTokens;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import com.devguard.user.User;
import com.devguard.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Recuperação de senha e confirmação de e-mail.
 *
 * As duas seguem a mesma receita:
 *   1. gerar um token aleatório e guardar só o HASH, com prazo;
 *   2. mandar o token por e-mail (provar que é dono da caixa de entrada);
 *   3. o link volta com o token, e o banco o marca como usado ATOMICAMENTE.
 */
@Service
public class AccountService {

    /** Limite de e-mails do mesmo tipo por usuário por hora: evita usar a DevGuard para encher a caixa de alguém. */
    static final int MAX_EMAILS_PER_HOUR = 3;

    private final UserRepository userRepository;
    private final AccountTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final SessionService sessionService;
    private final LoginAttemptService loginAttemptService;
    private final AuditService auditService;
    private final ApplicationEventPublisher events;

    public AccountService(UserRepository userRepository, AccountTokenRepository tokens, PasswordEncoder passwordEncoder,
                          SessionService sessionService, LoginAttemptService loginAttemptService,
                          AuditService auditService, ApplicationEventPublisher events) {
        this.userRepository = userRepository;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.sessionService = sessionService;
        this.loginAttemptService = loginAttemptService;
        this.auditService = auditService;
        this.events = events;
    }

    /**
     * "Esqueci minha senha". NÃO devolve nada e NÃO lança erro quando o e-mail
     * não existe: a resposta HTTP é a mesma (202) nos dois casos. Se fosse
     * diferente, qualquer um descobriria quais e-mails têm conta na DevGuard
     * (o que se chama de "enumeração de usuários") e montaria uma lista de
     * alvos para phishing.
     */
    @Transactional
    public void requestPasswordReset(String rawEmail, String ipAddress) {
        Optional<User> user = userRepository.findByEmail(User.normalizeEmail(rawEmail));
        if (user.isEmpty()) {
            return;
        }
        if (overHourlyLimit(user.get().getId(), AccountTokenPurpose.PASSWORD_RESET)) {
            // Silencioso pelo mesmo motivo: o limite não pode virar um "este e-mail existe".
            return;
        }
        issue(user.get(), AccountTokenPurpose.PASSWORD_RESET);
        auditService.record(new AuditEntry(null, user.get().getId(), "auth.password_reset_requested", "user",
                user.get().getId(), Map.of(), ipAddress));
    }

    /**
     * Troca a senha usando o token do e-mail. Efeitos colaterais, de propósito:
     *  - TODAS as sessões abertas caem (quem invadiu com a senha antiga sai);
     *  - o bloqueio por tentativas de login é zerado (a pessoa provou ser a dona);
     *  - o e-mail fica confirmado (o link chegou na caixa dela).
     */
    @Transactional
    public void resetPassword(String token, String newPassword, String ipAddress) {
        UUID userId = tokens.consume(SecureTokens.hash(token), AccountTokenPurpose.PASSWORD_RESET)
                .orElseThrow(() -> new BadRequestException(
                        "Este link de redefinição não vale mais: ele venceu, já foi usado ou foi substituído por um "
                                + "pedido mais novo. Peça outro em \"Esqueci minha senha\"."));
        User user = userRepository.findById(userId).orElseThrow(() -> new NotFoundException("Usuário não encontrado."));

        user.changePassword(passwordEncoder.encode(newPassword));
        user.markEmailVerified(Instant.now());
        // Força o UPDATE do usuário AGORA: a auditoria abaixo (JDBC, fora do
        // Hibernate) e o UPDATE em massa das sessões precisam ver o banco em dia.
        userRepository.saveAndFlush(user);

        int sessions = sessionService.revokeAll(userId, "password_reset", ipAddress);
        loginAttemptService.recordSuccess(user.getEmail());
        auditService.record(new AuditEntry(null, userId, "auth.password_reset", "user", userId,
                Map.of("sessionsRevoked", sessions), ipAddress));
    }

    /** Reenviar o e-mail de confirmação (usuário logado). */
    @Transactional
    public void requestEmailVerification(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new NotFoundException("Usuário não encontrado."));
        if (user.isEmailVerified()) {
            throw new ConflictException("Seu e-mail já está confirmado.");
        }
        if (overHourlyLimit(userId, AccountTokenPurpose.EMAIL_VERIFICATION)) {
            // Aqui pode avisar: a pessoa está logada, não há o que "descobrir".
            throw new ConflictException("Já mandamos " + MAX_EMAILS_PER_HOUR + " e-mails de confirmação na última hora. "
                    + "Confira a caixa de entrada e o spam, ou tente de novo mais tarde.");
        }
        issue(user, AccountTokenPurpose.EMAIL_VERIFICATION);
    }

    /** Confirma o e-mail pelo link. Não exige login: o link pode ser aberto no celular. */
    @Transactional
    public void verifyEmail(String token, String ipAddress) {
        UUID userId = tokens.consume(SecureTokens.hash(token), AccountTokenPurpose.EMAIL_VERIFICATION)
                .orElseThrow(() -> new BadRequestException(
                        "Este link de confirmação não vale mais: ele venceu, já foi usado ou um link mais novo foi "
                                + "enviado. Entre na sua conta e peça outro em \"Minha conta\"."));
        User user = userRepository.findById(userId).orElseThrow(() -> new NotFoundException("Usuário não encontrado."));
        user.markEmailVerified(Instant.now());
        userRepository.saveAndFlush(user);
        auditService.record(new AuditEntry(null, userId, "auth.email_verified", "user", userId, Map.of(), ipAddress));
    }

    private boolean overHourlyLimit(UUID userId, AccountTokenPurpose purpose) {
        return tokens.countSince(userId, purpose, Instant.now().minus(Duration.ofHours(1))) >= MAX_EMAILS_PER_HOUR;
    }

    private void issue(User user, AccountTokenPurpose purpose) {
        tokens.invalidateOpen(user.getId(), purpose);
        String token = SecureTokens.generate();
        tokens.insert(user.getId(), purpose, SecureTokens.hash(token), Instant.now().plus(purpose.ttl()));
        events.publishEvent(new AccountEmailRequested(user.getId(), user.getName(), user.getEmail(), purpose, token));
    }
}
