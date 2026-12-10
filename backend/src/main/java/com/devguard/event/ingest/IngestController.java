package com.devguard.event.ingest;

import com.devguard.config.OpenApiConfig;
import com.devguard.event.ingest.EventIngestionService.IngestResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * X-API-Key e não "Authorization: Bearer": o Spring Security trataria todo Bearer como JWT.
 * Corpo como String crua: com JSON quebrado, a rejeição ainda é gravada com o corpo original.
 * 202 tanto para evento novo quanto para duplicata: repetir o envio é seguro.
 */
@RestController
public class IngestController {

    private final EventIngestionService ingestionService;

    public IngestController(EventIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @Operation(summary = "Envia um evento do seu sistema",
            description = "Autentica pela chave do projeto (X-API-Key). Reenviar o mesmo eventId é seguro: vira duplicata.",
            security = @SecurityRequirement(name = OpenApiConfig.API_KEY))
    @PostMapping(path = "/api/ingest/events", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public IngestResult ingest(@Parameter(hidden = true) @RequestHeader(name = "X-API-Key", required = false) String apiKey,
                               @RequestBody(required = false) String body,
                               @Parameter(hidden = true) HttpServletRequest http) {
        return ingestionService.ingest(apiKey, body, http.getRemoteAddr());
    }
}
