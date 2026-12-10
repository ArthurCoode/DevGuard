package com.devguard.change;

import com.devguard.change.ChangeDtos.Page;
import com.devguard.change.ChangeDtos.PullRequestDetail;
import com.devguard.change.ChangeDtos.PullRequestView;
import com.devguard.change.ChangeDtos.RecentChange;
import com.devguard.change.ChangeRepository.Filter;
import com.devguard.change.ChangeRepository.PullRequestRow;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Ler PRs = VIEWER+ (título, autor e risco não são segredo dentro da organização). */
@Service
public class PullRequestService {

    static final int DEFAULT_LIMIT = 25;
    static final int MAX_LIMIT = 100;
    /** Quanto tempo antes do primeiro sinal uma mudança ainda é "recente" para o incidente. */
    public static final Duration RECENT_WINDOW = Duration.ofHours(24);

    private static final Set<String> STATES = Set.of("OPEN", "CLOSED", "MERGED");
    private static final Set<String> LEVELS = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    private final ChangeRepository repository;
    private final ProjectRepository projects;
    private final OrganizationAccess access;

    public PullRequestService(ChangeRepository repository, ProjectRepository projects, OrganizationAccess access) {
        this.repository = repository;
        this.projects = projects;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public Page<PullRequestView> list(UUID organizationId, UUID userId, UUID projectId, String state, String risk,
                                      String cursor, Integer limit) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);

        String normalizedState = null;
        if (state != null && !state.isBlank()) {
            normalizedState = state.trim().toUpperCase(Locale.ROOT);
            if (!STATES.contains(normalizedState)) {
                throw new BadRequestException("state deve ser OPEN, CLOSED ou MERGED.");
            }
        }
        List<String> levels = null;
        if (risk != null && !risk.isBlank()) {
            levels = List.of(risk.toUpperCase(Locale.ROOT).split(",")).stream().map(String::trim).toList();
            if (!LEVELS.containsAll(levels)) {
                throw new BadRequestException("risk aceita LOW, MEDIUM, HIGH e CRITICAL, separados por vírgula.");
            }
        }
        Instant cursorAt = null;
        UUID cursorId = null;
        if (cursor != null && !cursor.isBlank()) {
            try {
                String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\\|");
                cursorAt = Instant.parse(parts[0]);
                cursorId = UUID.fromString(parts[1]);
            } catch (RuntimeException e) {
                throw new BadRequestException("cursor inválido.");
            }
        }

        int pageSize = limit == null ? DEFAULT_LIMIT : Math.clamp(limit, 1, MAX_LIMIT);
        List<PullRequestRow> rows = repository.list(organizationId, projectId,
                new Filter(normalizedState, levels, cursorAt, cursorId), pageSize + 1);
        String next = null;
        if (rows.size() > pageSize) {
            rows = rows.subList(0, pageSize);
            PullRequestRow last = rows.getLast();
            next = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString((last.openedAt() + "|" + last.id()).getBytes(StandardCharsets.UTF_8));
        }
        return new Page<>(rows.stream().map(PullRequestService::view).toList(), next);
    }

    @Transactional(readOnly = true)
    public PullRequestDetail get(UUID organizationId, UUID userId, UUID projectId, UUID pullRequestId) {
        access.require(organizationId, userId, Role.VIEWER);
        PullRequestRow row = repository.findPullRequest(organizationId, projectId, pullRequestId)
                .orElseThrow(() -> new NotFoundException("Pull request não encontrado."));
        return new PullRequestDetail(view(row), row.headSha(), row.riskFactors(), row.files(), row.analyzedAt());
    }

    /** Sem checar acesso: quem chama (o detalhe do incidente) já checou. */
    public List<RecentChange> mergedBefore(UUID projectId, Instant firstSignalAt) {
        return repository.mergedBetween(projectId, firstSignalAt.minus(RECENT_WINDOW), firstSignalAt, 10).stream()
                .map(pr -> new RecentChange(pr.id(), pr.number(), pr.title(), pr.url(), pr.author(), pr.riskLevel(),
                        pr.riskScore(), pr.mergedAt(), Duration.between(pr.mergedAt(), firstSignalAt).toMinutes()))
                .toList();
    }

    static PullRequestView view(PullRequestRow row) {
        return new PullRequestView(row.id(), row.repository(), row.number(), row.title(), row.author(), row.url(),
                row.state(), row.draft(), row.baseBranch(), row.headBranch(), row.additions(), row.deletions(),
                row.changedFiles(), row.riskScore(), row.riskLevel(), row.openedAt(), row.mergedAt(), row.closedAt());
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projects.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }
}
