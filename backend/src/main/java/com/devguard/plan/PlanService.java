package com.devguard.plan;

import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import com.devguard.shared.web.ApiExceptions.PlanLimitException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Confere os limites do plano antes de criar projeto ou membro.
 *
 * "SELECT ... FOR UPDATE" na linha da organização: duas criações simultâneas esperam uma pela outra,
 * então não acontece de as duas contarem 2 de 3 e terminarem com 4. A trava dura só até o fim da transação
 * de quem chamou (por isso Propagation.MANDATORY: sem transação, a trava não serviria para nada).
 */
@Service
public class PlanService {

    private static final String PENDING_INVITATIONS = """
            SELECT count(*) FROM invitations
            WHERE organization_id = ? AND accepted_at IS NULL AND revoked_at IS NULL AND expires_at > now()
              AND email <> ?
            """;

    public record Usage(String plan, String label, int projects, int maxProjects, int members,
                        int pendingInvitations, int maxMembers) {
    }

    private final JdbcTemplate jdbc;
    private final OrganizationAccess access;

    public PlanService(JdbcTemplate jdbc, OrganizationAccess access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireCanCreateProject(UUID organizationId) {
        Plan plan = lockPlan(organizationId);
        int projects = count("SELECT count(*) FROM projects WHERE organization_id = ?", organizationId);
        if (Plan.exceeds(projects, plan.maxProjects())) {
            throw new PlanLimitException("projects", "O plano " + plan.label() + " permite até " + plan.maxProjects()
                    + " projetos. Para criar mais, mude para o plano " + plan.next().label() + ".");
        }
    }

    /** emailBeingInvited: um reconvite substitui o convite anterior, então esse não conta duas vezes. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireCanAddMember(UUID organizationId, String emailBeingInvited, boolean countPending) {
        Plan plan = lockPlan(organizationId);
        int used = members(organizationId)
                + (countPending ? count(PENDING_INVITATIONS, organizationId, emailBeingInvited == null ? "" : emailBeingInvited) : 0);
        if (Plan.exceeds(used, plan.maxMembers())) {
            throw new PlanLimitException("members", "O plano " + plan.label() + " permite até " + plan.maxMembers()
                    + " pessoas (contando convites pendentes). Revogue um convite ou mude para o plano "
                    + plan.next().label() + ".");
        }
    }

    @Transactional(readOnly = true)
    public Usage usage(UUID organizationId, UUID userId) {
        access.require(organizationId, userId, Role.VIEWER);
        Plan plan = planOf(organizationId, false);
        return new Usage(plan.name(), plan.label(),
                count("SELECT count(*) FROM projects WHERE organization_id = ?", organizationId), plan.maxProjects(),
                members(organizationId), count(PENDING_INVITATIONS, organizationId, ""), plan.maxMembers());
    }

    private Plan lockPlan(UUID organizationId) {
        return planOf(organizationId, true);
    }

    private Plan planOf(UUID organizationId, boolean lock) {
        return jdbc.query("SELECT plan FROM organizations WHERE id = ?" + (lock ? " FOR UPDATE" : ""),
                        (rs, i) -> Plan.valueOf(rs.getString("plan")), organizationId)
                .stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Organização não encontrada."));
    }

    private int members(UUID organizationId) {
        return count("SELECT count(*) FROM memberships WHERE organization_id = ?", organizationId);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
