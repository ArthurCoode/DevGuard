package com.devguard.alert;

public final class AlertPolicy {

    private AlertPolicy() {
    }

    public enum Type {
        OPERATIONS_STALLED,
        FAILURE_SPIKE,
        REJECTED_EVENTS,
        NO_EVENTS
    }

    public enum Decision {
        OPEN,
        KEEP_OPEN,
        RESOLVE,
        NONE
    }

    public static boolean isFiring(Type type, long metric, int threshold) {
        return switch (type) {
            case NO_EVENTS -> metric == 0;
            case OPERATIONS_STALLED, FAILURE_SPIKE, REJECTED_EVENTS -> metric >= threshold;
        };
    }

    /** Só as transições (OPEN e RESOLVE) notificam; permanecer num estado não. */
    public static Decision decide(boolean firing, boolean hasOpenAlert) {
        if (firing) {
            return hasOpenAlert ? Decision.KEEP_OPEN : Decision.OPEN;
        }
        return hasOpenAlert ? Decision.RESOLVE : Decision.NONE;
    }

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
