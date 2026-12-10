package com.devguard.shared.web;

public final class ApiExceptions {

    private ApiExceptions() {
    }

    public static class BadRequestException extends RuntimeException {
        public BadRequestException(String message) {
            super(message);
        }
    }

    public static class NotFoundException extends RuntimeException {
        public NotFoundException(String message) {
            super(message);
        }
    }

    public static class ForbiddenException extends RuntimeException {
        public ForbiddenException(String message) {
            super(message);
        }
    }

    public static class ConflictException extends RuntimeException {
        public ConflictException(String message) {
            super(message);
        }
    }

    public static class UnauthorizedException extends RuntimeException {
        public UnauthorizedException(String message) {
            super(message);
        }
    }

    /** 429: o cliente pode tentar de novo depois de retryAfterSeconds (vai no cabeçalho Retry-After). */
    public static class TooManyRequestsException extends RuntimeException {
        private final long retryAfterSeconds;

        public TooManyRequestsException(String message, long retryAfterSeconds) {
            super(message);
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public long retryAfterSeconds() {
            return retryAfterSeconds;
        }
    }

    /** 402: a ação passa do limite do plano. O corpo diz qual limite e qual plano resolve. */
    public static class PlanLimitException extends RuntimeException {
        private final String limit;

        public PlanLimitException(String limit, String message) {
            super(message);
            this.limit = limit;
        }

        public String limit() {
            return limit;
        }
    }
}
