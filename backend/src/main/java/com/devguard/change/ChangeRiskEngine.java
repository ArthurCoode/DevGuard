package com.devguard.change;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Risco de uma mudança por regras, sem IA: cada fator soma pontos e diz por quê.
 * Mesma filosofia do diagnóstico de incidentes: explicável, previsível e sem mandar código para fora.
 * Os pontos são heurística, não verdade: servem para ordenar a revisão, não para bloquear o merge.
 */
public final class ChangeRiskEngine {

    public enum Level { LOW, MEDIUM, HIGH, CRITICAL }

    public record FileChange(String path, String status, int additions, int deletions) {
    }

    /** files nulo = lista de arquivos desconhecida (sem token do GitHub): o risco usa só os totais. */
    public record Facts(int additions, int deletions, int changedFiles, List<FileChange> files) {
    }

    public record Factor(String code, String title, String detail, int points) {
    }

    public record Assessment(int score, Level level, List<Factor> factors) {
    }

    private static final Pattern MIGRATION = Pattern.compile(
            "(^|/)(db/)?migrations?/|(^|/)flyway/|(^|/)liquibase/|\\.sql$|(^|/)alembic/|(^|/)prisma/migrations/");
    private static final Set<String> SENSITIVE_WORDS = Set.of(
            "auth", "authentication", "authorization", "security", "login", "password", "passwords", "session",
            "sessions", "token", "tokens", "oauth", "jwt", "permission", "permissions", "role", "roles", "payment",
            "payments", "billing", "checkout", "invoice", "invoices", "pix", "crypto", "cipher", "credential",
            "credentials", "secret", "secrets");
    private static final Pattern WORD_BOUNDARY = Pattern.compile("[/._\\-]+|(?<=[a-z0-9])(?=[A-Z])");
    private static final Pattern INFRA = Pattern.compile(
            "(^|/)dockerfile|docker-compose[^/]*\\.ya?ml$|(^|/)compose\\.ya?ml$|^\\.github/workflows/|\\.tf$|"
                    + "(^|/)k8s/|(^|/)helm/|(^|/)application[^/]*\\.(ya?ml|properties)$|(^|/)\\.env|nginx[^/]*\\.conf$");
    private static final Pattern DEPENDENCIES = Pattern.compile(
            "(^|/)(pom\\.xml|build\\.gradle(\\.kts)?|package\\.json|package-lock\\.json|pnpm-lock\\.yaml|yarn\\.lock|"
                    + "requirements\\.txt|pyproject\\.toml|go\\.mod|go\\.sum|cargo\\.toml|composer\\.json|gemfile)$");
    private static final Pattern TEST = Pattern.compile(
            "(^|/)(src/test|tests?|__tests__|e2e|spec)/|(test|spec)s?\\.[a-z]+$|_test\\.[a-z]+$|Test\\.java$|IT\\.java$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DOCS = Pattern.compile("\\.(md|txt|rst|adoc)$|(^|/)docs?/|(^|/)license", Pattern.CASE_INSENSITIVE);

    private ChangeRiskEngine() {
    }

    public static Assessment assess(Facts facts) {
        List<Factor> factors = new ArrayList<>();
        int lines = facts.additions() + facts.deletions();

        if (lines > 1000) {
            factors.add(new Factor("SIZE_HUGE", "Mudança muito grande",
                    lines + " linhas alteradas. Revisões longas deixam passar mais erros; dá para dividir?", 25));
        } else if (lines > 400) {
            factors.add(new Factor("SIZE_LARGE", "Mudança grande", lines + " linhas alteradas.", 15));
        } else if (lines > 150) {
            factors.add(new Factor("SIZE_MEDIUM", "Mudança média", lines + " linhas alteradas.", 5));
        }

        if (facts.changedFiles() > 50) {
            factors.add(new Factor("SPREAD_HUGE", "Espalhada por muitos arquivos",
                    facts.changedFiles() + " arquivos: o impacto é difícil de prever.", 15));
        } else if (facts.changedFiles() > 20) {
            factors.add(new Factor("SPREAD_LARGE", "Muitos arquivos", facts.changedFiles() + " arquivos alterados.", 8));
        }

        if (facts.files() == null) {
            factors.add(new Factor("FILES_UNKNOWN", "Arquivos não analisados",
                    "Sem token de leitura do GitHub, só os totais do PR entram na conta. "
                            + "Configure o token na integração para ver banco, segurança e testes.", 0));
            return finish(factors);
        }

        List<FileChange> files = facts.files();
        List<FileChange> code = files.stream().filter(f -> !DOCS.matcher(f.path()).find()).toList();

        addIfAny(factors, files, p -> MIGRATION.matcher(lower(p)).find(), "DATABASE_MIGRATION",
                "Altera o esquema do banco", "Migrations são difíceis de desfazer e podem travar tabelas em produção", 20);
        addIfAny(factors, code, ChangeRiskEngine::isSensitive, "SENSITIVE_AREA",
                "Mexe em área sensível", "Autenticação, permissões ou pagamento: um erro aqui vaza dado ou dinheiro", 15);
        addIfAny(factors, files, p -> INFRA.matcher(lower(p)).find(), "INFRA_CONFIG",
                "Muda configuração ou infraestrutura", "Pode quebrar o deploy ou o ambiente, não só o código", 10);
        addIfAny(factors, files, p -> DEPENDENCIES.matcher(lower(p)).find(), "DEPENDENCIES",
                "Atualiza dependências", "Bibliotecas novas mudam comportamento sem aparecer no diff do seu código", 8);

        boolean touchesSource = code.stream().map(FileChange::path).anyMatch(p -> !TEST.matcher(p).find()
                && !INFRA.matcher(lower(p)).find() && !DEPENDENCIES.matcher(lower(p)).find());
        boolean touchesTests = files.stream().map(FileChange::path).anyMatch(p -> TEST.matcher(p).find());
        if (touchesSource && !touchesTests && lines > 30) {
            factors.add(new Factor("NO_TESTS", "Nenhum teste alterado",
                    "O código mudou e nenhum arquivo de teste acompanhou.", 10));
        }

        long removed = facts.files().stream().filter(f -> "removed".equals(f.status())).count();
        if (removed >= 5) {
            factors.add(new Factor("FILES_REMOVED", "Remove arquivos", removed + " arquivos apagados.", 5));
        }

        if (!code.isEmpty() || files.isEmpty() || factors.stream().anyMatch(f -> f.points() > 0)) {
            return finish(factors);
        }
        factors.add(new Factor("DOCS_ONLY", "Só documentação", "Nenhum arquivo de código foi alterado.", 0));
        return finish(factors);
    }

    static Level levelOf(int score) {
        if (score >= 70) {
            return Level.CRITICAL;
        }
        if (score >= 45) {
            return Level.HIGH;
        }
        if (score >= 20) {
            return Level.MEDIUM;
        }
        return Level.LOW;
    }

    private static Assessment finish(List<Factor> factors) {
        int score = Math.min(100, factors.stream().mapToInt(Factor::points).sum());
        List<Factor> ordered = factors.stream()
                .sorted((a, b) -> Integer.compare(b.points(), a.points()))
                .toList();
        return new Assessment(score, levelOf(score), ordered);
    }

    static boolean isSensitive(String path) {
        for (String word : WORD_BOUNDARY.split(path)) {
            if (SENSITIVE_WORDS.contains(word.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static String lower(String path) {
        return path.toLowerCase(Locale.ROOT);
    }

    private static void addIfAny(List<Factor> factors, List<FileChange> files, Predicate<String> test, String code,
                                 String title, String why, int points) {
        List<String> hits = files.stream().map(FileChange::path).filter(test).toList();
        if (hits.isEmpty()) {
            return;
        }
        String examples = String.join(", ", hits.stream().limit(3).toList()) + (hits.size() > 3 ? "…" : "");
        factors.add(new Factor(code, title, why + ". Arquivos: " + examples + ".", points));
    }
}
