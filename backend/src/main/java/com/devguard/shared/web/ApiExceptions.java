package com.devguard.shared.web;

/**
 * Exceções genéricas usadas por qualquer módulo. O GlobalExceptionHandler
 * converte cada uma no status HTTP correspondente.
 */
public final class ApiExceptions {

    private ApiExceptions() {
    }

    /** 400: a requisição tem um valor que não dá para usar (ex.: cursor adulterado). */
    public static class BadRequestException extends RuntimeException {
        public BadRequestException(String message) {
            super(message);
        }
    }

    /** 404. */
    public static class NotFoundException extends RuntimeException {
        public NotFoundException(String message) {
            super(message);
        }
    }

    /** 403: a pessoa está autenticada e é membro, mas o papel não permite a ação. */
    public static class ForbiddenException extends RuntimeException {
        public ForbiddenException(String message) {
            super(message);
        }
    }

    /** 409: a ação conflita com o estado atual (ex.: nome duplicado). */
    public static class ConflictException extends RuntimeException {
        public ConflictException(String message) {
            super(message);
        }
    }
}
