package com.devguard.plan;

import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PlanLimitIntegrationTest extends IntegrationTest {

    @Test
    void planoGratuitoLimitaProjetosEOBusinessLibera() throws Exception {
        Account arthur = register("Arthur");
        String projects = projectsUrl(arthur.organizationId());
        for (int i = 1; i <= Plan.FREE.maxProjects(); i++) {
            postAs(arthur, projects, json("name", "Projeto " + i)).andExpect(status().isCreated());
        }
        postAs(arthur, projects, json("name", "Um a mais"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.limit").value("projects"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("plano Pro")));

        getAs(arthur, "/api/organizations/" + arthur.organizationId() + "/plan")
                .andExpect(jsonPath("$.plan").value("FREE"))
                .andExpect(jsonPath("$.projects").value(3))
                .andExpect(jsonPath("$.maxProjects").value(3))
                .andExpect(jsonPath("$.members").value(1));

        jdbc.update("UPDATE organizations SET plan = 'BUSINESS' WHERE id = ?", arthur.organizationId());
        postAs(arthur, projects, json("name", "Agora pode")).andExpect(status().isCreated());
        getAs(arthur, "/api/organizations/" + arthur.organizationId() + "/plan")
                .andExpect(jsonPath("$.maxProjects").value(-1));
    }

    @Test
    void convitesPendentesContamNoLimiteDeMembrosMasReconviteNao() throws Exception {
        Account arthur = register("Arthur");
        String invitations = "/api/organizations/" + arthur.organizationId() + "/invitations";
        for (int i = 1; i < Plan.FREE.maxMembers(); i++) {
            postAs(arthur, invitations, json("email", "pessoa" + i + "@test.dev", "role", "DEVELOPER"))
                    .andExpect(status().isCreated());
        }
        // 1 membro + 4 convites = 5: o próximo convite passa do limite...
        postAs(arthur, invitations, json("email", "sexta@test.dev", "role", "DEVELOPER"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.limit").value("members"));
        // ...mas reconvidar alguém já convidado só troca o convite.
        postAs(arthur, invitations, json("email", "pessoa1@test.dev", "role", "VIEWER"))
                .andExpect(status().isCreated());

        getAs(arthur, "/api/organizations/" + arthur.organizationId() + "/plan")
                .andExpect(jsonPath("$.pendingInvitations").value(4))
                .andExpect(jsonPath("$.maxMembers").value(5));
    }
}
