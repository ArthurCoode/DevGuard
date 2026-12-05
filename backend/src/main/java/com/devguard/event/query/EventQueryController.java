package com.devguard.event.query;

import com.devguard.event.query.EventViews.EventDetail;
import com.devguard.event.query.EventViews.EventFilter;
import com.devguard.event.query.EventViews.EventSummary;
import com.devguard.event.query.EventViews.Page;
import com.devguard.event.query.EventViews.RejectedEventView;
import com.devguard.shared.security.CurrentUser;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}")
public class EventQueryController {

    private final EventQueryService queryService;

    public EventQueryController(EventQueryService queryService) {
        this.queryService = queryService;
    }

    /** Ex.: /events?environment=production&status=failure&limit=20&cursor=... */
    @GetMapping("/events")
    public Page<EventSummary> list(@AuthenticationPrincipal Jwt jwt,
                                   @PathVariable UUID organizationId,
                                   @PathVariable UUID projectId,
                                   @RequestParam(required = false) String environment,
                                   @RequestParam(required = false) String name,
                                   @RequestParam(required = false) String source,
                                   @RequestParam(required = false) String status,
                                   @RequestParam(required = false) String correlationId,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                   @RequestParam(required = false) String cursor,
                                   @RequestParam(required = false) Integer limit) {
        EventFilter filter = new EventFilter(environment, name, source, status, correlationId, from, to, cursor, limit);
        return queryService.list(organizationId, CurrentUser.id(jwt), projectId, filter);
    }

    @GetMapping("/events/{eventId}")
    public EventDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                           @PathVariable UUID projectId, @PathVariable UUID eventId) {
        return queryService.get(organizationId, CurrentUser.id(jwt), projectId, eventId);
    }

    @GetMapping("/rejected-events")
    public List<RejectedEventView> listRejected(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                                @PathVariable UUID projectId) {
        return queryService.listRejected(organizationId, CurrentUser.id(jwt), projectId);
    }
}
