package com.devguard.auth;

/**
 * Exceções de negócio da autenticação. Ficam juntas por serem pequenas
 * e usadas só aqui. O GlobalExceptionHandler traduz cada uma para o
 * status HTTP certo.
 */
public final class AuthExceptions {

    private AuthExceptions() {
    }

    /** 409 Conflict. */
    public static class EmailAlreadyInUseException extends RuntimeException {
        public EmailAlreadyInUseException() {
            super("Já existe uma conta com este e-mail.");
        }
    }

    /**
     * 401 Unauthorized. A mensagem é a MESMA para "e-mail não existe" e
     * "senha errada": se fossem diferentes, um atacante descobriria quais
     * e-mails têm conta na plataforma (enumeração de usuários).
     */
    public static class InvalidCredentialsException extends RuntimeException {
        public InvalidCredentialsException() {
            super("E-mail ou senha inválidos.");
        }
    }

    /** 429 Too Many Requests. */
    public static class TooManyLoginAttemptsException extends RuntimeException {
        public TooManyLoginAttemptsException() {
            super("Muitas tentativas de login. Aguarde alguns minutos e tente novamente.");
        }
    }
}
