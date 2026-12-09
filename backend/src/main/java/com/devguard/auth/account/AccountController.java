package com.devguard.auth.account;

import com.devguard.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Rotas de recuperação de conta. As três de /api/auth são PÚBLICAS (ver
 * SecurityConfig): quem esqueceu a senha não consegue estar logado.
 *
 * 202 Accepted (e não 200/204) no "esqueci a senha" e no reenvio: o pedido
 * foi ACEITO, mas o resultado (o e-mail chegar) acontece depois e fora do
 * nosso controle.
 */
@RestController
public class AccountController {

    private final AccountService service;

    public AccountController(AccountService service) {
        this.service = service;
    }

    public record ForgotPasswordRequest(@NotBlank @Email @Size(max = 254) String email) {
    }

    /** Mesmas regras de senha do cadastro (RegisterRequest): 8 a 72 caracteres (72 é o limite do BCrypt). */
    public record ResetPasswordRequest(@NotBlank String token, @NotBlank @Size(min = 8, max = 72) String password) {
    }

    public record VerifyEmailRequest(@NotBlank String token) {
    }

    @PostMapping("/api/auth/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgot(@Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest http) {
        service.requestPasswordReset(request.email(), http.getRemoteAddr());
    }

    @PostMapping("/api/auth/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@Valid @RequestBody ResetPasswordRequest request, HttpServletRequest http) {
        service.resetPassword(request.token(), request.password(), http.getRemoteAddr());
    }

    @PostMapping("/api/auth/email/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verify(@Valid @RequestBody VerifyEmailRequest request, HttpServletRequest http) {
        service.verifyEmail(request.token(), http.getRemoteAddr());
    }

    /** Esta exige login: reenviar a confirmação do PRÓPRIO e-mail. */
    @PostMapping("/api/me/email-verification")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void resendVerification(@AuthenticationPrincipal Jwt jwt) {
        service.requestEmailVerification(CurrentUser.id(jwt));
    }
}
