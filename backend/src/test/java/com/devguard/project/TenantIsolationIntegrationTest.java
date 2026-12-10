package com.devguard.project;

import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Nenhuma organização pode acessar dados de outra. Maria conhece os ids do Arthur e tenta usá-los de todas as formas:
 * toda tentativa deve dar 404, e os dados do Arthur continuam intactos.
 * Todo módulo novo que guardar dados por organização deve ganhar testes neste formato.
 */
class TenantIsolationIntegrationTest extends IntegrationTest {

    private Account arthur;
    private Account maria;
    private UUID arthurProject;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        maria = register("Maria");
        arthurProject = createProject(arthur, "API de Pagamentos");
    }

    @Test
    void outraOrganizacaoNaoListaProjetos() throws Exception {
        getAs(maria, projectsUrl(arthur.organizationId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void outraOrganizacaoNaoLeProjetoMesmoConhecendoOId() throws Exception {
        getAs(maria, projectsUrl(arthur.organizationId()) + "/" + arthurProject)
                .andExpect(status().isNotFound());
    }

    @Test
    void outraOrganizacaoNaoAlteraNemRemoveProjeto() throws Exception {
        String url = projectsUrl(arthur.organizationId()) + "/" + arthurProject;

        patchAs(maria, url, json("name", "Invadido")).andExpect(status().isNotFound());
        deleteAs(maria, url).andExpect(status().isNotFound());

        getAs(arthur, url)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("API de Pagamentos"));
    }

    /**
     * IDOR: Maria usa a URL da própria organização (passa na checagem de acesso) com o id do projeto do Arthur.
     * Só a consulta filtrada por organização impede o vazamento.
     */
    @Test
    void projetoDeOutraOrganizacaoNaoEhAlcancavelPelaUrlDaPropriaOrganizacao() throws Exception {
        String viaOrgDaMaria = projectsUrl(maria.organizationId()) + "/" + arthurProject;

        getAs(maria, viaOrgDaMaria).andExpect(status().isNotFound());
        patchAs(maria, viaOrgDaMaria, json("name", "Invadido")).andExpect(status().isNotFound());
        deleteAs(maria, viaOrgDaMaria).andExpect(status().isNotFound());
        postAs(maria, viaOrgDaMaria + "/environments", json("name", "Backdoor"))
                .andExpect(status().isNotFound());
    }

    @Test
    void ambienteDeOutraOrganizacaoNaoPodeSerRemovido() throws Exception {
        String project = body(getAs(arthur, projectsUrl(arthur.organizationId()) + "/" + arthurProject));
        String environmentId = JsonPath.read(project, "$.environments[0].id");

        deleteAs(maria, projectsUrl(arthur.organizationId()) + "/" + arthurProject + "/environments/" + environmentId)
                .andExpect(status().isNotFound());
        deleteAs(maria, projectsUrl(maria.organizationId()) + "/" + arthurProject + "/environments/" + environmentId)
                .andExpect(status().isNotFound());

        getAs(arthur, projectsUrl(arthur.organizationId()) + "/" + arthurProject)
                .andExpect(jsonPath("$.environments.length()").value(3));
    }

    @Test
    void listagemDevolveApenasProjetosDaPropriaOrganizacao() throws Exception {
        createProject(maria, "Projeto da Maria");

        String listaDaMaria = body(getAs(maria, projectsUrl(maria.organizationId())).andExpect(status().isOk()));
        List<String> nomes = JsonPath.read(listaDaMaria, "$[*].name");

        assertThat(nomes).containsExactly("Projeto da Maria");
    }
}
