package com.devguard.event.ingest;

import com.devguard.event.ingest.EventIngestionService.IngestResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Porta de entrada dos eventos (spec 6.2).
 *
 * Autenticação por chave no header X-API-Key, e não "Authorization: Bearer":
 * o Spring Security tenta interpretar todo Bearer como JWT, e a chave não é
 * um JWT. Um header próprio deixa claro que este endpoint é para MÁQUINAS.
 *
 * O corpo chega como String crua (e não como objeto já convertido) porque,
 * se o JSON estiver quebrado, ainda queremos registrar a rejeição com o
 * corpo original — o que seria impossível se o Spring falhasse antes.
 *
 * 202 Accepted: "recebido". O mesmo status vale para evento novo e para
 * duplicata — repetir o envio é seguro e o cliente não precisa tratar diferente.
 */
@RestController
public class IngestController {

    private final EventIngestionService ingestionService;

    public IngestController(EventIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @PostMapping(path = "/api/ingest/events", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public IngestResult ingest(@RequestHeader(name = "X-API-Key", required = false) String apiKey,
                               @RequestBody(required = false) String body,
                               HttpServletRequest http) {
        return ingestionService.ingest(apiKey, body, http.getRemoteAddr());
    }
}
