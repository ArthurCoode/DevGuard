package com.devguard.alert;

/**
 * As duas decisões do sistema de alertas, isoladas em código puro e testável:
 *  1. o problema está acontecendo agora? (isFiring)
 *  2. o que fazer com o alerta, dado o estado anterior? (decide)
 */
public final class AlertPolicy {

    private AlertPolicy() {
    }

    public enum Type {
        /** Operações paradas (sequência STALLED) na janela: "operações incompletas" / "eventos ausentes". */
        OPERATIONS_STALLED,
        /** Eventos com status FAILURE na janela: "falhas recorrentes" / "aumento de erros". */
        FAILURE_SPIKE,
        /** Eventos rejeitados pela validação na janela: integração enviando dados errados. */
        REJECTED_EVENTS,
        /** Nenhum evento recebido na janela: "eventos não recebidos" — a integração pode ter caído. */
        NO_EVENTS
    }

    public enum Decision {
        /** Começou agora: abrir alerta e notificar. */
        OPEN,
        /** Continua acontecendo: atualizar o alerta existente, SEM notificar de novo. */
        KEEP_OPEN,
        /** Parou: resolver o alerta e notificar que voltou ao normal. */
        RESOLVE,
        /** Nada acontecendo e nada aberto. */
        NONE
    }

    public static boolean isFiring(Type type, long metric, int threshold) {
        return switch (type) {
            case NO_EVENTS -> metric == 0;
            case OPERATIONS_STALLED, FAILURE_SPIKE, REJECTED_EVENTS -> metric >= threshold;
        };
    }

    /**
     * Uma pequena máquina de estados. Só as TRANSIÇÕES geram notificação
     * (OPEN e RESOLVE); a permanência num estado (KEEP_OPEN, NONE) não.
     * É isso que separa um sistema de alertas útil de um que vira spam e
     * passa a ser ignorado.
     */
    public static Decision decide(boolean firing, boolean hasOpenAlert) {
        if (firing) {
            return hasOpenAlert ? Decision.KEEP_OPEN : Decision.OPEN;
        }
        return hasOpenAlert ? Decision.RESOLVE : Decision.NONE;
    }

    /** Título curto e humano para tela e assunto de e-mail. */
    public static String title(Type type, long metric, int windowMinutes, String projectName) {
        String window = windowMinutes == 1 ? "no último minuto" : "nos últimos " + windowMinutes + " minutos";
        return switch (type) {
            case OPERATIONS_STALLED -> metric + plural(metric, " operação parada", " operações paradas")
                    + " em " + projectName + " " + window;
            case FAILURE_SPIKE -> metric + plural(metric, " evento com falha", " eventos com falha")
                    + " em " + projectName + " " + window;
            case REJECTED_EVENTS -> metric + plural(metric, " evento rejeitado", " eventos rejeitados")
                    + " em " + projectName + " " + window;
            case NO_EVENTS -> "Nenhum evento recebido em " + projectName + " " + window;
        };
    }

    private static String plural(long count, String singular, String plural) {
        return count == 1 ? singular : plural;
    }
}
