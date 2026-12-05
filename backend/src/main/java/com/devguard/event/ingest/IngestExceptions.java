package com.devguard.event.ingest;

import java.util.List;

public final class IngestExceptions {

    private IngestExceptions() {
    }

    /** 401. Mesma mensagem para chave ausente, malformada, inexistente ou revogada. */
    public static class InvalidApiKeyException extends RuntimeException {
        public InvalidApiKeyException() {
            super("Chave de API ausente, inválida ou revogada. Envie-a no header X-API-Key.");
        }
    }

    /** 400, com a lista de todos os problemas encontrados. */
    public static class EventRejectedException extends RuntimeException {
        private final List<String> errors;

        public EventRejectedException(String reason, List<String> errors) {
            super(reason);
            this.errors = List.copyOf(errors);
        }

        public List<String> getErrors() {
            return errors;
        }
    }

    /** 413. */
    public static class PayloadTooLargeException extends RuntimeException {
        public PayloadTooLargeException(int maxBytes) {
            super("O evento excede o tamanho máximo de " + (maxBytes / 1024) + " KB.");
        }
    }
}
