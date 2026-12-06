package com.devguard.event.sequence;

import com.devguard.event.sequence.SequenceDtos.SequenceRequest;
import com.devguard.event.sequence.SequenceDtos.SequenceView;
import com.devguard.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * PUT (e não PATCH) na edição: a sequência é enviada INTEIRA e substitui a
 * anterior. Para uma lista ordenada de etapas, "mande tudo de novo" é bem
 * mais simples e menos ambíguo do que descrever o que mudou.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}/sequences")
public class SequenceController {

    private final SequenceService sequenceService;

    public SequenceController(SequenceService sequenceService) {
        this.sequenceService = sequenceService;
    }

    @GetMapping
    public List<SequenceView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                   @PathVariable UUID projectId) {
        return sequenceService.list(organizationId, CurrentUser.id(jwt), projectId);
    }

    @GetMapping("/{sequenceId}")
    public SequenceView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                            @PathVariable UUID projectId, @PathVariable UUID sequenceId) {
        return sequenceService.get(organizationId, CurrentUser.id(jwt), projectId, sequenceId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SequenceView create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                               @PathVariable UUID projectId, @Valid @RequestBody SequenceRequest request,
                               HttpServletRequest http) {
        return sequenceService.create(organizationId, CurrentUser.id(jwt), projectId, request, http.getRemoteAddr());
    }

    @PutMapping("/{sequenceId}")
    public SequenceView update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                               @PathVariable UUID projectId, @PathVariable UUID sequenceId,
                               @Valid @RequestBody SequenceRequest request, HttpServletRequest http) {
        return sequenceService.update(organizationId, CurrentUser.id(jwt), projectId, sequenceId, request,
                http.getRemoteAddr());
    }

    @DeleteMapping("/{sequenceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                       @PathVariable UUID projectId, @PathVariable UUID sequenceId, HttpServletRequest http) {
        sequenceService.delete(organizationId, CurrentUser.id(jwt), projectId, sequenceId, http.getRemoteAddr());
    }
}
