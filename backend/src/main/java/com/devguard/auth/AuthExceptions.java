package com.devguard.auth;

public final class AuthExceptions {

    private AuthExceptions() {
    }

    public static class EmailAlreadyInUseException extends RuntimeException {
        public EmailAlreadyInUseException() {
            super("Já existe uma conta com este e-mail.");
        }
    }

    /** Mesma mensagem para e-mail inexistente e senha errada: evita enumeração de usuários. */
    public static class InvalidCredentialsException extends RuntimeException {
        public InvalidCredentialsException() {
            super("E-mail ou senha inválidos.");
        }
    }

    public static class TooManyLoginAttemptsException extends RuntimeException {
        public TooManyLoginAttemptsException() {
            super("Muitas tentativas de login. Aguarde alguns minutos e tente novamente.");
        }
    }

    /** Mesma mensagem para token inexistente, expirado, revogado ou reutilizado. */
    public static class InvalidRefreshTokenException extends RuntimeException {
        public InvalidRefreshTokenException() {
            super("Sessão inválida ou expirada. Faça login novamente.");
        }
    }

    /** Também usada quando a sessão existe, mas é de outro usuário. */
    public static class SessionNotFoundException extends RuntimeException {
        public SessionNotFoundException() {
            super("Sessão não encontrada.");
        }
    }
}
