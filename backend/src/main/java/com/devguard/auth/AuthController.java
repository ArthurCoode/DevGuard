package com.devguard.auth;

import com.devguard.auth.dto.AuthResponse;
import com.devguard.auth.dto.LoginRequest;
import com.devguard.auth.dto.RefreshRequest;
import com.devguard.auth.dto.RegisterRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * O controller só traduz HTTP <-> Java: recebe, valida (@Valid) e delega.
 * Nenhuma regra de negócio mora aqui — ela fica nos serviços, que podem ser
 * reutilizados e testados sem HTTP.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request, HttpServletRequest http) {
        return authService.register(request, http.getRemoteAddr(), http.getHeader(HttpHeaders.USER_AGENT));
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return authService.login(request, http.getRemoteAddr(), http.getHeader(HttpHeaders.USER_AGENT));
    }

    /** Público: é usado justamente quando o access token já expirou. */
    @PostMapping("/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshRequest request, HttpServletRequest http) {
        return authService.refresh(request.refreshToken(), http.getRemoteAddr());
    }

    /** Exige token: encerra a sessão a que o próprio token pertence. */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http) {
        authService.logout(UUID.fromString(jwt.getSubject()),
                UUID.fromString(jwt.getClaimAsString("sid")), http.getRemoteAddr());
    }
}
