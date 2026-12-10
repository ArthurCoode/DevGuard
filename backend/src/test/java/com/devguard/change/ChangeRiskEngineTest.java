package com.devguard.change;

import com.devguard.change.ChangeRiskEngine.Assessment;
import com.devguard.change.ChangeRiskEngine.Facts;
import com.devguard.change.ChangeRiskEngine.Factor;
import com.devguard.change.ChangeRiskEngine.FileChange;
import com.devguard.change.ChangeRiskEngine.Level;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChangeRiskEngineTest {

    private static FileChange file(String path) {
        return new FileChange(path, "modified", 10, 2);
    }

    private static Assessment assess(int lines, String... paths) {
        List<FileChange> files = List.of(paths).stream().map(ChangeRiskEngineTest::file).toList();
        return ChangeRiskEngine.assess(new Facts(lines, 0, files.size(), files));
    }

    private static List<String> codes(Assessment assessment) {
        return assessment.factors().stream().map(Factor::code).toList();
    }

    @Test
    void mudancaPequenaComTesteEhBaixoRisco() {
        Assessment a = assess(40, "src/main/java/app/OrderService.java", "src/test/java/app/OrderServiceTest.java");
        assertThat(a.level()).isEqualTo(Level.LOW);
        assertThat(a.score()).isZero();
        assertThat(a.factors()).isEmpty();
    }

    @Test
    void migrationEAreaSensivelSemTesteSomamERecebemNivelAlto() {
        Assessment a = assess(220,
                "backend/src/main/resources/db/migration/V9__add_column.sql",
                "backend/src/main/java/app/auth/AuthService.java");
        assertThat(codes(a)).containsExactly("DATABASE_MIGRATION", "SENSITIVE_AREA", "NO_TESTS", "SIZE_MEDIUM");
        assertThat(a.score()).isEqualTo(20 + 15 + 10 + 5);
        assertThat(a.level()).isEqualTo(Level.HIGH);
    }

    @Test
    void reconhecePalavraSensivelEmCamelCaseMasNaoDentroDeOutraPalavra() {
        assertThat(ChangeRiskEngine.isSensitive("src/PaymentGateway.ts")).isTrue();
        assertThat(ChangeRiskEngine.isSensitive("app/checkout/page.tsx")).isTrue();
        assertThat(ChangeRiskEngine.isSensitive("src/user_sessions.py")).isTrue();
        assertThat(ChangeRiskEngine.isSensitive("src/AuthorProfile.tsx")).isFalse();
        assertThat(ChangeRiskEngine.isSensitive("src/tokenizer/Lexer.java")).isFalse();
    }

    @Test
    void infraEDependenciasContam() {
        Assessment a = assess(20, ".github/workflows/ci.yml", "backend/pom.xml", "Dockerfile");
        assertThat(codes(a)).containsExactly("INFRA_CONFIG", "DEPENDENCIES");
        assertThat(a.factors().getFirst().detail()).contains(".github/workflows/ci.yml", "Dockerfile");
    }

    @Test
    void tamanhoEEspalhamentoValemMesmoSemListaDeArquivos() {
        Assessment a = ChangeRiskEngine.assess(new Facts(900, 300, 60, null));
        assertThat(codes(a)).containsExactly("SIZE_HUGE", "SPREAD_HUGE", "FILES_UNKNOWN");
        assertThat(a.score()).isEqualTo(40);
        assertThat(a.level()).isEqualTo(Level.MEDIUM);
    }

    @Test
    void soDocumentacaoNaoTemRisco() {
        Assessment a = assess(500, "README.md", "docs/deploy.md");
        assertThat(codes(a)).containsExactly("SIZE_LARGE");
        assertThat(ChangeRiskEngine.assess(new Facts(10, 0, 1, List.of(file("README.md")))).factors())
                .extracting(Factor::code).containsExactly("DOCS_ONLY");
    }

    @Test
    void pontuacaoTemTetoDe100() {
        List<FileChange> files = new java.util.ArrayList<>();
        for (int i = 0; i < 60; i++) {
            files.add(new FileChange("src/old/File" + i + ".java", "removed", 0, 50));
        }
        files.add(file("db/migration/V2__x.sql"));
        files.add(file("src/auth/Login.java"));
        files.add(file("Dockerfile"));
        files.add(file("package.json"));
        Assessment a = ChangeRiskEngine.assess(new Facts(2000, 3000, files.size(), files));
        assertThat(a.score()).isEqualTo(100);
        assertThat(a.level()).isEqualTo(Level.CRITICAL);
    }

    @Test
    void faixasDeNivel() {
        assertThat(ChangeRiskEngine.levelOf(0)).isEqualTo(Level.LOW);
        assertThat(ChangeRiskEngine.levelOf(19)).isEqualTo(Level.LOW);
        assertThat(ChangeRiskEngine.levelOf(20)).isEqualTo(Level.MEDIUM);
        assertThat(ChangeRiskEngine.levelOf(45)).isEqualTo(Level.HIGH);
        assertThat(ChangeRiskEngine.levelOf(70)).isEqualTo(Level.CRITICAL);
    }
}
