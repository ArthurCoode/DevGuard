package com.devguard.incident;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Diagnóstico por regras, sem IA: explicável, previsível, sem custo e sem dado do cliente saindo.
 * Sinais de mundos diferentes (alerta de eventos + divergência de dados) dão confiança alta.
 * Calculado na leitura: melhorar uma regra melhora até incidentes antigos.
 */
public final class DiagnosisEngine {

    public enum Confidence { LOW, MEDIUM, HIGH }

    public record Signal(UUID id, IncidentSignal.Kind kind, String alertType, Set<String> divergenceTypes,
                         String title, boolean active, Instant occurredAt) {

        boolean isAlert(String type) {
            return kind == IncidentSignal.Kind.ALERT && type.equals(alertType);
        }

        boolean hasDivergence(String type) {
            return kind == IncidentSignal.Kind.DIVERGENCES && divergenceTypes.contains(type);
        }

        boolean isRunFailure() {
            return kind == IncidentSignal.Kind.INTEGRITY_RUN_FAILED;
        }
    }

    public record Evidence(UUID signalId, String title, boolean active) {
    }

    /** Pull request integrado (merge), vindo da análise de mudanças. */
    public record Change(UUID id, int number, String title, String riskLevel, Instant mergedAt) {
    }

    /** Mudança integrada até este tempo antes do primeiro sinal vira suspeita. */
    static final Duration SUSPECT_WINDOW = Duration.ofHours(6);

    public record Hypothesis(String code, String title, Confidence confidence, String explanation,
                             List<Evidence> evidence, List<String> checks) {
    }

    public record Diagnosis(List<Hypothesis> hypotheses, List<String> observations) {
    }

    private static final Predicate<Signal> NO_EVENTS = s -> s.isAlert("NO_EVENTS");
    private static final Predicate<Signal> FAILURE_SPIKE = s -> s.isAlert("FAILURE_SPIKE");
    private static final Predicate<Signal> STALLED = s -> s.isAlert("OPERATIONS_STALLED");
    private static final Predicate<Signal> REJECTED = s -> s.isAlert("REJECTED_EVENTS");
    private static final Predicate<Signal> MISSING_IN_B = s -> s.hasDivergence("MISSING_IN_RIGHT");
    private static final Predicate<Signal> MISSING_IN_A = s -> s.hasDivergence("MISSING_IN_LEFT");
    private static final Predicate<Signal> STATUS_DIFF = s -> s.hasDivergence("STATUS_MISMATCH");
    private static final Predicate<Signal> VALUE_DIFF = s -> s.hasDivergence("VALUE_MISMATCH");
    private static final Predicate<Signal> TIME_DIFF = s -> s.hasDivergence("TIME_MISMATCH");
    private static final Predicate<Signal> DUPLICATE = s -> s.hasDivergence("DUPLICATE");
    private static final Predicate<Signal> RUN_FAILED = Signal::isRunFailure;
    private static final Predicate<Signal> ANY_ALERT = s -> s.kind() == IncidentSignal.Kind.ALERT;

    private DiagnosisEngine() {
    }

    public static Diagnosis diagnose(List<Signal> signals) {
        return diagnose(signals, List.of());
    }

    public static Diagnosis diagnose(List<Signal> signals, List<Change> changes) {
        List<Hypothesis> hypotheses = new ArrayList<>();
        Rules rules = new Rules(signals, hypotheses);

        // 1. A origem parou de mandar eventos.
        rules.when(NO_EVENTS)
                .strongerWith(MISSING_IN_B.or(STALLED))
                .add("INTEGRATION_DOWN", "Integração fora do ar",
                        "Nenhum evento está chegando. Quando, ao mesmo tempo, registros deixam de aparecer no destino "
                                + "ou operações param no meio, o mais provável é que o sistema que envia (ou o caminho "
                                + "até a DevGuard) tenha caído.",
                        List.of("O serviço que envia os eventos está no ar? Veja health check e logs.",
                                "Houve deploy, troca de chave de API ou de credencial pouco antes do primeiro sinal?",
                                "A fila/worker que publica os eventos está consumindo? Há mensagens acumuladas?"));

        // 2. O destino está recusando: falhas em série + dados que não chegaram ou ficaram pendentes.
        rules.when(FAILURE_SPIKE)
                .strongerWith(MISSING_IN_B.or(STATUS_DIFF))
                .add("DOWNSTREAM_FAILURE", "Falha no sistema de destino",
                        "As operações estão falhando em série. Se, junto, pedidos não chegam ao destino ou ficam com "
                                + "status desatualizado, o problema provavelmente está no sistema que recebe "
                                + "(ERP, gateway de pagamento, API parceira).",
                        List.of("Qual é a mensagem de erro mais comum nos eventos com falha?",
                                "O sistema de destino está no ar? Mudou endpoint, certificado ou limite de requisições?",
                                "As falhas começaram num horário exato (deploy, virada de janela de manutenção)?"));

        // 3. Fluxo começa e não termina: fila ou worker travado.
        rules.when(STALLED)
                .strongerWith(STATUS_DIFF.or(MISSING_IN_B))
                .add("STUCK_PROCESSING", "Processamento assíncrono travado",
                        "Operações começam e não terminam. Com status divergentes entre os sistemas, o padrão é de "
                                + "uma etapa assíncrona parada: fila, worker, webhook ou job agendado.",
                        List.of("Os workers/consumidores da fila estão rodando? Há mensagens presas ou em DLQ?",
                                "Os webhooks de retorno (ex.: confirmação de pagamento) estão chegando?",
                                "Algum job agendado deixou de rodar no horário?"));

        // 4. Alguém mudou o formato dos dados.
        rules.when(REJECTED)
                .strongerWith(VALUE_DIFF.or(TIME_DIFF))
                .add("CONTRACT_CHANGE", "Mudança de formato (contrato) dos dados",
                        "Eventos estão sendo rejeitados pela validação. Com valores ou datas divergentes, o mais provável "
                                + "é que um deploy tenha mudado o formato: campo renomeado, unidade diferente "
                                + "(centavos x reais), fuso horário.",
                        List.of("Compare um evento rejeitado com um aceito: que campo mudou?",
                                "Houve deploy no sistema que envia os eventos pouco antes do primeiro sinal?",
                                "Valores divergentes por um fator fixo (x100, x1000) indicam troca de unidade."));

        // 5. Duplicados: reprocessamento sem idempotência (pior quando há falhas -> retries).
        rules.when(DUPLICATE)
                .strongerWith(FAILURE_SPIKE)
                .add("DUPLICATE_PROCESSING", "Reprocessamento gerando duplicados",
                        "O mesmo identificador aparece mais de uma vez. Junto com falhas em série, é o sinal clássico de "
                                + "retentativas (retry) sem idempotência: a operação foi feita, a resposta se perdeu e "
                                + "ela foi feita de novo.",
                        List.of("O sistema que grava usa chave de idempotência ou restrição UNIQUE?",
                                "Houve reprocessamento manual ou reenvio em lote recentemente?",
                                "Os duplicados têm horários muito próximos (segundos)? Então é retry."));

        // 6. Dados divergem sem nenhum alerta de eventos: falha silenciosa de sincronização.
        rules.when(MISSING_IN_B)
                .onlyIfNone(ANY_ALERT)
                .add("SILENT_SYNC_FAILURE", "Sincronização com falha silenciosa",
                        "Registros não chegaram ao destino, mas o fluxo de eventos parece normal. O padrão é de uma "
                                + "exportação/sincronização que falha sem avisar (job em lote, integração por arquivo).",
                        List.of("O job de exportação/sincronização rodou no último horário? Terminou com sucesso?",
                                "Os registros ausentes têm algo em comum (mesmo dia, mesmo canal, mesmo valor)?",
                                "O destino rejeitou algum lote? Veja os logs de importação do outro lado."));

        // 7. Valores e status diferentes sem alerta: regra de negócio diferente entre os sistemas.
        rules.when(VALUE_DIFF.or(STATUS_DIFF))
                .onlyIfNone(ANY_ALERT)
                .add("BUSINESS_RULE_MISMATCH", "Regra de cálculo ou de mapeamento diferente entre os sistemas",
                        "Os dois lados têm o registro, mas discordam no conteúdo. Sem falhas de integração, costuma ser "
                                + "regra de negócio: desconto ou frete calculado só de um lado, arredondamento, "
                                + "status mapeado de forma diferente.",
                        List.of("A diferença é sempre a mesma (frete fixo, % de desconto)? Então é regra de cálculo.",
                                "Os status divergentes são sempre o mesmo par? Revise o mapa de equivalência da regra.",
                                "Alguma mudança recente em preço, promoção ou tabela de status?"));

        // 8. Registro no destino sem origem: alguém criando dados por fora.
        rules.when(MISSING_IN_A)
                .add("CREATED_OUTSIDE_FLOW", "Registros criados fora do fluxo normal",
                        "Existem registros no destino que não vieram da origem: lançamento manual, outro sistema "
                                + "escrevendo na mesma base ou importação avulsa.",
                        List.of("Quem tem permissão de criar esses registros direto no destino?",
                                "Há outro sistema ou script integrado ao mesmo destino?"))
                .withConfidence(Confidence.LOW);

        // 9. A verificação não conseguiu ler: o problema pode estar escondido.
        rules.when(RUN_FAILED)
                .strongerWith(NO_EVENTS)
                .add("BLIND_SPOT", "Conexão de dados inacessível",
                        "A conferência de dados não conseguiu ler uma das conexões. Enquanto isso durar, dados novos que "
                                + "não batem ficam invisíveis. Junto com \"nenhum evento\", indica infraestrutura fora do ar "
                                + "(banco, rede, VPN).",
                        List.of("A mensagem de erro da execução diz o motivo (senha, tabela, rede)?",
                                "O banco de origem está no ar e aceitando conexões do IP da DevGuard?",
                                "A senha do usuário de leitura foi trocada ou expirou?"));

        // 10. Algo foi publicado pouco antes do primeiro sintoma.
        recentChange(signals, changes).ifPresent(hypotheses::add);

        hypotheses.sort(Comparator.comparing(Hypothesis::confidence).reversed()
                .thenComparing(h -> -h.evidence().size()));
        return new Diagnosis(List.copyOf(hypotheses), observations(signals));
    }

    /**
     * O merge não é o deploy, mas costuma ficar perto dele; por isso a janela é larga e a confiança vem do risco do PR.
     * Só a mudança mais arriscada vira a hipótese; as outras aparecem na lista de mudanças recentes do incidente.
     */
    static java.util.Optional<Hypothesis> recentChange(List<Signal> signals, List<Change> changes) {
        if (signals.isEmpty() || changes == null || changes.isEmpty()) {
            return java.util.Optional.empty();
        }
        Signal first = signals.stream().min(Comparator.comparing(Signal::occurredAt)).orElseThrow();
        Instant from = first.occurredAt().minus(SUSPECT_WINDOW);
        List<Change> suspects = changes.stream()
                .filter(c -> c.mergedAt() != null && !c.mergedAt().isBefore(from) && !c.mergedAt().isAfter(first.occurredAt()))
                .sorted(Comparator.comparing((Change c) -> riskRank(c.riskLevel())).reversed()
                        .thenComparing(Change::mergedAt, Comparator.reverseOrder()))
                .toList();
        if (suspects.isEmpty()) {
            return java.util.Optional.empty();
        }
        Change top = suspects.getFirst();
        long minutes = Duration.between(top.mergedAt(), first.occurredAt()).toMinutes();
        String others = suspects.size() > 1
                ? " Outras " + (suspects.size() - 1) + " mudança(s) entraram nas " + SUSPECT_WINDOW.toHours()
                        + " horas anteriores."
                : "";
        Confidence confidence = switch (top.riskLevel()) {
            case "HIGH", "CRITICAL" -> Confidence.HIGH;
            case "MEDIUM" -> Confidence.MEDIUM;
            default -> Confidence.LOW;
        };
        return java.util.Optional.of(new Hypothesis("RECENT_CHANGE", "Mudança publicada pouco antes do problema", confidence,
                "O PR #" + top.number() + " (\"" + top.title() + "\"), de risco " + riskLabel(top.riskLevel())
                        + ", foi integrado " + describeMinutes(minutes) + " antes do primeiro sinal." + others,
                List.of(new Evidence(first.id(), first.title(), first.active())),
                List.of("O deploy desse PR aconteceu logo antes do primeiro sinal? Confira o horário do deploy.",
                        "Os arquivos alterados tocam o fluxo que está falhando? Veja os fatores de risco do PR.",
                        "Reverter (revert) ou desligar a feature flag faz o sintoma parar? Então a causa está confirmada.")));
    }

    private static int riskRank(String level) {
        return switch (level) {
            case "CRITICAL" -> 3;
            case "HIGH" -> 2;
            case "MEDIUM" -> 1;
            default -> 0;
        };
    }

    private static String riskLabel(String level) {
        return switch (level) {
            case "CRITICAL" -> "crítico";
            case "HIGH" -> "alto";
            case "MEDIUM" -> "médio";
            default -> "baixo";
        };
    }

    private static String describeMinutes(long minutes) {
        if (minutes < 1) {
            return "menos de 1 minuto";
        }
        if (minutes < 120) {
            return minutes + " min";
        }
        return (minutes / 60) + " h";
    }

    static List<String> observations(List<Signal> signals) {
        List<String> observations = new ArrayList<>();
        signals.stream().min(Comparator.comparing(Signal::occurredAt))
                .ifPresent(first -> observations.add("Primeiro sintoma: " + first.title() + "."));
        long active = signals.stream().filter(Signal::active).count();
        if (!signals.isEmpty() && active == 0) {
            observations.add("Todos os sinais pararam. Se a causa foi entendida, o problema pode ser encerrado.");
        } else if (active < signals.size()) {
            observations.add(active + " de " + signals.size() + " sinais ainda ativos.");
        }
        return observations;
    }

    /** Uma regra dispara com a condição principal (MEDIUM) e sobe para HIGH com um sinal de reforço. */
    private static final class Rules {
        private final List<Signal> signals;
        private final List<Hypothesis> out;

        Rules(List<Signal> signals, List<Hypothesis> out) {
            this.signals = signals;
            this.out = out;
        }

        Rule when(Predicate<Signal> main) {
            return new Rule(this, main);
        }
    }

    private static final class Rule {
        private final Rules rules;
        private final Predicate<Signal> main;
        private Predicate<Signal> booster = s -> false;
        private Predicate<Signal> blocker = s -> false;
        private Hypothesis added;

        Rule(Rules rules, Predicate<Signal> main) {
            this.rules = rules;
            this.main = main;
        }

        Rule strongerWith(Predicate<Signal> booster) {
            this.booster = booster;
            return this;
        }

        Rule onlyIfNone(Predicate<Signal> blocker) {
            this.blocker = blocker;
            return this;
        }

        Rule add(String code, String title, String explanation, List<String> checks) {
            List<Signal> mainSignals = rules.signals.stream().filter(main).toList();
            if (mainSignals.isEmpty() || rules.signals.stream().anyMatch(blocker)) {
                return this;
            }
            List<Signal> boosters = rules.signals.stream().filter(booster).filter(s -> !mainSignals.contains(s)).toList();
            List<Evidence> evidence = new ArrayList<>();
            for (Signal signal : mainSignals) {
                evidence.add(new Evidence(signal.id(), signal.title(), signal.active()));
            }
            for (Signal signal : boosters) {
                evidence.add(new Evidence(signal.id(), signal.title(), signal.active()));
            }
            added = new Hypothesis(code, title, boosters.isEmpty() ? Confidence.MEDIUM : Confidence.HIGH, explanation,
                    List.copyOf(evidence), checks);
            rules.out.add(added);
            return this;
        }

        Rule withConfidence(Confidence confidence) {
            if (added != null) {
                rules.out.remove(added);
                added = new Hypothesis(added.code(), added.title(), confidence, added.explanation(), added.evidence(),
                        added.checks());
                rules.out.add(added);
            }
            return this;
        }
    }
}
