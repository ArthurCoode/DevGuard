package com.devguard.project;

import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RoleAuthorizationIntegrationTest extends IntegrationTest {

    private Account arthur;
    private Account maria;
    private UUID project;
    private String projectsUrl;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        maria = register("Maria");
        project = createProject(arthur, "API de Pagamentos");
        projectsUrl = projectsUrl(arthur.organizationId());
    }

    @Test
    void viewerPodeLerMasNaoPodeAlterar() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);

        getAs(maria, projectsUrl).andExpect(status().isOk());
        getAs(maria, projectsUrl + "/" + project).andExpect(status().isOk());

        postAs(maria, projectsUrl, json("name", "Novo")).andExpect(status().isForbidden());
        patchAs(maria, projectsUrl + "/" + project, json("name", "Renomeado")).andExpect(status().isForbidden());
        deleteAs(maria, projectsUrl + "/" + project).andExpect(status().isForbidden());
    }

    @Test
    void developerNaoGerenciaProjetos() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.DEVELOPER);

        getAs(maria, projectsUrl).andExpect(status().isOk());
        postAs(maria, projectsUrl, json("name", "Novo")).andExpect(status().isForbidden());
        postAs(maria, projectsUrl + "/" + project + "/environments", json("name", "QA"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminGerenciaProjetosEAmbientes() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.ADMIN);

        postAs(maria, projectsUrl, json("name", "Novo")).andExpect(status().isCreated());
        postAs(maria, projectsUrl + "/" + project + "/environments", json("name", "QA"))
                .andExpect(status().isCreated());
        deleteAs(maria, projectsUrl + "/" + project).andExpect(status().isNoContent());
    }

    /** O papel não está no JWT: é consultado no banco a cada requisição, então a promoção vale com o mesmo token. */
    @Test
    void mudancaDePapelValeImediatamenteSemNovoLogin() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);
        postAs(maria, projectsUrl, json("name", "Novo")).andExpect(status().isForbidden());

        changeRole(arthur.organizationId(), maria.userId(), Role.ADMIN);
        postAs(maria, projectsUrl, json("name", "Novo")).andExpect(status().isCreated());

        changeRole(arthur.organizationId(), maria.userId(), Role.VIEWER);
        postAs(maria, projectsUrl, json("name", "Outro")).andExpect(status().isForbidden());
    }

    @Test
    void respostaProibidaExplicaOPapelNecessario() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);

        postAs(maria, projectsUrl, json("name", "Novo"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(containsString("VIEWER")))
                .andExpect(jsonPath("$.detail").value(containsString("ADMIN")));
    }
}
