package com.devguard.change;

import com.devguard.change.ChangeRiskEngine.Factor;
import com.devguard.change.ChangeRiskEngine.FileChange;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ChangeDtos {

    private ChangeDtos() {
    }

    /** accessToken: nulo mantém o atual, vazio remove. Nunca volta na resposta (só hasAccessToken). */
    public record SaveIntegrationRequest(
            @NotBlank @Size(max = 200)
            @Pattern(regexp = "^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$", message = "use o formato dono/repositorio")
            String repository,
            @Size(max = 500) String accessToken
    ) {
    }

    public record IntegrationView(boolean configured, String repository, String webhookUrl, boolean hasAccessToken,
                                  Instant lastDeliveryAt, String lastDeliveryStatus, Instant createdAt) {
    }

    /** webhookSecret só vem preenchido ao criar ou girar o segredo: é a única vez que ele aparece. */
    public record SavedIntegration(IntegrationView integration, String webhookSecret) {
    }

    public record PullRequestView(UUID id, String repository, int number, String title, String author, String url,
                                  String state, boolean draft, String baseBranch, String headBranch, int additions,
                                  int deletions, int changedFiles, int riskScore, String riskLevel, Instant openedAt,
                                  Instant mergedAt, Instant closedAt) {
    }

    /** files nulo = lista de arquivos não buscada (integração sem token). */
    public record PullRequestDetail(PullRequestView pullRequest, String headSha, List<Factor> factors,
                                    List<FileChange> files, Instant analyzedAt) {
    }

    public record Page<T>(List<T> items, String nextCursor) {
    }

    /** Mudança integrada antes do primeiro sinal de um incidente. */
    public record RecentChange(UUID id, int number, String title, String url, String author, String riskLevel,
                               int riskScore, Instant mergedAt, long minutesBeforeFirstSignal) {
    }

    public record WebhookResult(String status) {
    }
}
