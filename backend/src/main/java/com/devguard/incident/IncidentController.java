package com.devguard.incident;

import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.incident.IncidentDtos.IncidentDetail;
import com.devguard.incident.IncidentDtos.IncidentView;
import com.devguard.incident.IncidentDtos.Page;
import com.devguard.shared.security.CurrentUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}/incidents")
public class IncidentController {

    private final IncidentService service;

    public IncidentController(IncidentService service) {
        this.service = service;
    }

    /** Ex.: ?status=OPEN,INVESTIGATING,MITIGATED&limit=25&cursor=... */
    @GetMapping
    public Page<IncidentView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                   @PathVariable UUID projectId,
                                   @RequestParam(required = false) Set<Status> status,
                                   @RequestParam(required = false) String cursor,
                                   @RequestParam(required = false) Integer limit) {
        return service.list(organizationId, CurrentUser.id(jwt), projectId, status, cursor, limit);
    }

    @GetMapping("/{incidentId}")
    public IncidentDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                              @PathVariable UUID projectId, @PathVariable UUID incidentId) {
        return service.get(organizationId, CurrentUser.id(jwt), projectId, incidentId);
    }
}
