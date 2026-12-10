package com.devguard.change;

import com.devguard.change.ChangeDtos.WebhookResult;
import com.devguard.change.ChangeRepository.IntegrationRow;
import com.devguard.change.ChangeRepository.PullRequestData;
import com.devguard.change.ChangeRepository.PullRequestRow;
import com.devguard.change.ChangeRiskEngine.Assessment;
import com.devguard.change.ChangeRiskEngine.Facts;
import com.devguard.change.ChangeRiskEngine.FileChange;
import com.devguard.shared.security.SecretCipher;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.UnauthorizedException;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Recebe os webhooks do GitHub. A ordem importa:
 * 1) assinatura (sem ela, nada do corpo é confiável), 2) entrega repetida, 3) só então interpreta o JSON.
 * Projeto inexistente e assinatura errada dão a MESMA resposta: quem testa ids não descobre quais existem.
 */
@Service
public class GitHubWebhookService {

    public static final int MAX_BODY_BYTES = 2 * 1024 * 1024;

    private static final Set<String> PR_ACTIONS = Set.of(
            "opened", "reopened", "synchronize", "edited", "closed", "ready_for_review", "converted_to_draft");

    private final ChangeRepository repository;
    private final SecretCipher cipher;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher events;
    private final MeterRegistry meters;

    public GitHubWebhookService(ChangeRepository repository, SecretCipher cipher, ObjectMapper objectMapper,
                                ApplicationEventPublisher events, MeterRegistry meters) {
        this.repository = repository;
        this.cipher = cipher;
        this.objectMapper = objectMapper;
        this.events = events;
        this.meters = meters;
    }

    /** Pedido para buscar os arquivos depois do commit: a chamada ao GitHub não segura a transação nem o webhook. */
    public record FilesRequested(UUID pullRequestId, UUID projectId, String repository, int number, String headSha) {
    }

    @Transactional
    public WebhookResult handle(UUID projectId, String event, String deliveryId, String signature, byte[] body) {
        IntegrationRow integration = repository.findIntegration(projectId).orElse(null);
        if (integration == null || !GitHubSignature.isValid(body, signature,
                cipher.decrypt(integration.secretCipher(), GitHubIntegrationService.secretContext(projectId)))) {
            meters.counter("devguard.github.webhooks", "status", "bad_signature").increment();
            throw new UnauthorizedException("Assinatura do webhook inválida.");
        }
        if (deliveryId == null || deliveryId.isBlank() || deliveryId.length() > 100 || event == null || event.isBlank()) {
            throw new BadRequestException("Cabeçalhos X-GitHub-Delivery e X-GitHub-Event são obrigatórios.");
        }
        if (!repository.registerDelivery(deliveryId, projectId, event)) {
            return new WebhookResult("duplicate");
        }

        String status = switch (event) {
            case "ping" -> "ping";
            case "pull_request" -> pullRequest(integration, parse(body));
            default -> "ignored";
        };
        repository.recordDeliveryStatus(projectId, status);
        meters.counter("devguard.github.webhooks", "status", status.startsWith("pull_request.") ? "pull_request" : status)
                .increment();
        return new WebhookResult(status);
    }

    private String pullRequest(IntegrationRow integration, JsonNode root) {
        String action = root.path("action").asString("");
        if (!PR_ACTIONS.contains(action)) {
            return "ignored";
        }
        String repositoryName = root.path("repository").path("full_name").asString("");
        if (!repositoryName.equalsIgnoreCase(integration.repository())) {
            // Webhook configurado na organização do GitHub manda de todos os repositórios: só um interessa.
            return "other_repository";
        }
        JsonNode pr = root.path("pull_request");
        int number = pr.path("number").asInt(0);
        if (number <= 0) {
            throw new BadRequestException("pull_request.number ausente.");
        }

        Instant mergedAt = instant(pr.path("merged_at"));
        String state = mergedAt != null ? "MERGED" : "closed".equals(pr.path("state").asString("")) ? "CLOSED" : "OPEN";
        PullRequestData data = new PullRequestData(integration.repository(), number,
                truncate(pr.path("title").asString("(sem título)"), 500),
                truncate(pr.path("user").path("login").asString(null), 100),
                truncate(pr.path("html_url").asString(null), 500),
                truncate(pr.path("base").path("ref").asString(null), 255),
                truncate(pr.path("head").path("ref").asString(null), 255),
                truncate(pr.path("head").path("sha").asString(null), 64),
                state, pr.path("draft").asBoolean(false),
                pr.path("additions").asInt(0), pr.path("deletions").asInt(0), pr.path("changed_files").asInt(0),
                instantOr(pr.path("created_at"), Instant.now()), mergedAt, instant(pr.path("closed_at")));

        // Mesmo commit (ex.: só mudou o título): a lista de arquivos que já temos continua valendo.
        List<FileChange> files = repository.findPullRequest(integration.projectId(), integration.repository(), number)
                .filter(old -> old.files() != null && old.headSha() != null && old.headSha().equals(data.headSha()))
                .map(PullRequestRow::files)
                .orElse(null);
        Assessment risk = ChangeRiskEngine.assess(new Facts(data.additions(), data.deletions(), data.changedFiles(), files));
        UUID id = repository.upsertPullRequest(integration.organizationId(), integration.projectId(), data, files, risk);

        if (files == null && integration.tokenCipher() != null) {
            events.publishEvent(new FilesRequested(id, integration.projectId(), integration.repository(), number,
                    data.headSha()));
        }
        return "pull_request." + action.toLowerCase(Locale.ROOT);
    }

    private JsonNode parse(byte[] body) {
        try {
            return objectMapper.readTree(body);
        } catch (JacksonException e) {
            throw new BadRequestException("O corpo do webhook não é um JSON válido.");
        }
    }

    private static Instant instant(JsonNode node) {
        return instantOr(node, null);
    }

    private static Instant instantOr(JsonNode node, Instant fallback) {
        String value = node.asString(null);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Instant.parse(value);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
