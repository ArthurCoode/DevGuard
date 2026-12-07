package com.devguard.incident;

import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.incident.IncidentDtos.AssigneeRequest;
import com.devguard.incident.IncidentDtos.CommentRequest;
import com.devguard.incident.IncidentDtos.IncidentDetail;
import com.devguard.incident.IncidentDtos.IncidentView;
import com.devguard.incident.IncidentDtos.Page;
import com.devguard.incident.IncidentDtos.SeverityRequest;
import com.devguard.incident.IncidentDtos.StatusRequest;
import com.devguard.incident.IncidentDtos.Summary;
import com.devguard.incident.IncidentService.ListParams;
import com.devguard.integrity.run.DivergenceSync.Severity;
import com.devguard.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/** Mesma organização das divergências: ações como sub-recursos (/status, /assignee, /severity, /comments). */
@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}/incidents")
public class IncidentController {

    private final IncidentService service;

    public IncidentController(IncidentService service) {
        this.service = service;
    }

    /** Ex.: ?status=OPEN,INVESTIGATING,MITIGATED&severity=CRITICAL,HIGH&assignee=me&limit=25&cursor=... */
    @GetMapping
    public Page<IncidentView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                   @PathVariable UUID projectId,
                                   @RequestParam(required = false) Set<Status> status,
                                   @RequestParam(required = false) Set<Severity> severity,
                                   @RequestParam(required = false) String assignee,
                                   @RequestParam(required = false) String cursor,
                                   @RequestParam(required = false) Integer limit) {
        return service.list(organizationId, CurrentUser.id(jwt), projectId,
                new ListParams(status, severity, assignee, cursor, limit));
    }

    @GetMapping("/summary")
    public Summary summary(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                           @PathVariable UUID projectId) {
        return service.summary(organizationId, CurrentUser.id(jwt), projectId);
    }

    @GetMapping("/{incidentId}")
    public IncidentDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                              @PathVariable UUID projectId, @PathVariable UUID incidentId) {
        return service.get(organizationId, CurrentUser.id(jwt), projectId, incidentId);
    }

    @PostMapping("/{incidentId}/status")
    public IncidentDetail changeStatus(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                       @PathVariable UUID projectId, @PathVariable UUID incidentId,
                                       @Valid @RequestBody StatusRequest request, HttpServletRequest http) {
        return service.changeStatus(organizationId, CurrentUser.id(jwt), projectId, incidentId, request.status(),
                request.note(), request.rootCause(), request.resolutionSummary(), http.getRemoteAddr());
    }

    @PutMapping("/{incidentId}/assignee")
    public IncidentDetail assign(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                 @PathVariable UUID projectId, @PathVariable UUID incidentId,
                                 @RequestBody AssigneeRequest request, HttpServletRequest http) {
        return service.assign(organizationId, CurrentUser.id(jwt), projectId, incidentId, request.userId(),
                http.getRemoteAddr());
    }

    @PutMapping("/{incidentId}/severity")
    public IncidentDetail changeSeverity(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                         @PathVariable UUID projectId, @PathVariable UUID incidentId,
                                         @Valid @RequestBody SeverityRequest request, HttpServletRequest http) {
        return service.changeSeverity(organizationId, CurrentUser.id(jwt), projectId, incidentId,
                request.severity(), http.getRemoteAddr());
    }

    @PostMapping("/{incidentId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentDetail comment(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                  @PathVariable UUID projectId, @PathVariable UUID incidentId,
                                  @Valid @RequestBody CommentRequest request) {
        return service.comment(organizationId, CurrentUser.id(jwt), projectId, incidentId, request.note());
    }
}
