package com.devguard.change;

import com.devguard.change.ChangeDtos.WebhookResult;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Rota pública: quem autentica é a assinatura HMAC (X-Hub-Signature-256), não o JWT.
 * Corpo em bytes crus: a assinatura é sobre exatamente o que chegou.
 */
@RestController
public class GitHubWebhookController {

    private final GitHubWebhookService service;

    public GitHubWebhookController(GitHubWebhookService service) {
        this.service = service;
    }

    @Operation(summary = "Recebe webhooks do GitHub (pull_request e ping)",
            description = "Autenticado pela assinatura X-Hub-Signature-256 com o segredo gerado na integração.")
    @SecurityRequirements
    @PostMapping("/api/integrations/github/webhook/{projectId}")
    public WebhookResult receive(@PathVariable UUID projectId,
                                 @RequestHeader(name = "X-GitHub-Event", required = false) String event,
                                 @RequestHeader(name = "X-GitHub-Delivery", required = false) String deliveryId,
                                 @RequestHeader(name = "X-Hub-Signature-256", required = false) String signature,
                                 @RequestBody(required = false) byte[] body) {
        if (body == null) {
            throw new BadRequestException("Corpo vazio.");
        }
        if (body.length > GitHubWebhookService.MAX_BODY_BYTES) {
            throw new BadRequestException("Corpo maior que 2 MB.");
        }
        return service.handle(projectId, event, deliveryId, signature, body);
    }
}
