package com.devguard.organization;

import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Convites e gestão de membros.
 *
 * Cenário: Arthur é OWNER da empresa; Maria e João são usuários de fora,
 * cada um com a própria organização.
 */
class MemberManagementIntegrationTest extends IntegrationTest {

    private Account arthur;
    private Account maria;
    private Account joao;
    private String membersUrl;
    private String invitationsUrl;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        maria = register("Maria");
        joao = register("Joao");
        membersUrl = "/api/organizations/" + arthur.organizationId() + "/members";
        invitationsUrl = "/api/organizations/" + arthur.organizationId() + "/invitations";
    }

    // ------------------------------------------------------------- convites

    @Test
    void conviteAceitoTornaAPessoaMembroComOPapelConvidado() throws Exception {
        String token = invite(arthur, maria.email(), Role.DEVELOPER);

        postAs(maria, "/api/invitations/accept", json("token", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("DEVELOPER"));

        getAs(maria, "/api/me").andExpect(jsonPath("$.organizations.length()").value(2));
        getAs(maria, projectsUrl(arthur.organizationId())).andExpect(status().isOk());
    }

    @Test
    void conviteNaoPodeSerAceitoPorOutroEmail() throws Exception {
        String token = invite(arthur, maria.email(), Role.DEVELOPER);

        postAs(joao, "/api/invitations/accept", json("token", token)).andExpect(status().isForbidden());
        // O convite continua válido para a pessoa certa.
        postAs(maria, "/api/invitations/accept", json("token", token)).andExpect(status().isOk());
    }

    @Test
    void conviteSoPodeSerUsadoUmaVez() throws Exception {
        String token = invite(arthur, maria.email(), Role.VIEWER);

        postAs(maria, "/api/invitations/accept", json("token", token)).andExpect(status().isOk());
        postAs(maria, "/api/invitations/accept", json("token", token)).andExpect(status().isNotFound());
    }

    @Test
    void conviteExpiradoNaoFunciona() throws Exception {
        String token = invite(arthur, maria.email(), Role.VIEWER);
        jdbc.update("update invitations set expires_at = now() - interval '1 minute' where organization_id = ?",
                arthur.organizationId());

        postAs(maria, "/api/invitations/accept", json("token", token)).andExpect(status().isNotFound());
    }

    @Test
    void reconvidarSubstituiOConviteAnterior() throws Exception {
        String primeiro = invite(arthur, maria.email(), Role.VIEWER);
        String segundo = invite(arthur, maria.email(), Role.ADMIN);

        postAs(maria, "/api/invitations/accept", json("token", primeiro)).andExpect(status().isNotFound());
        postAs(maria, "/api/invitations/accept", json("token", segundo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void naoConvidaQuemJaEhMembro() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);

        postAs(arthur, invitationsUrl, json("email", maria.email(), "role", "VIEWER"))
                .andExpect(status().isConflict());
    }

    @Test
    void adminNaoConvidaOwnerEViewerNaoConvidaNinguem() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.ADMIN);
        addMember(arthur.organizationId(), joao.userId(), Role.VIEWER);

        postAs(maria, invitationsUrl, json("email", "novo@test.dev", "role", "OWNER"))
                .andExpect(status().isForbidden());
        postAs(maria, invitationsUrl, json("email", "novo@test.dev", "role", "DEVELOPER"))
                .andExpect(status().isCreated());
        postAs(joao, invitationsUrl, json("email", "outro@test.dev", "role", "VIEWER"))
                .andExpect(status().isForbidden());
    }

    @Test
    void conviteRevogadoNaoPodeSerAceito() throws Exception {
        String response = body(postAs(arthur, invitationsUrl, json("email", maria.email(), "role", "VIEWER")));
        String invitationId = JsonPath.read(response, "$.invitation.id");
        String token = JsonPath.read(response, "$.token");

        deleteAs(arthur, invitationsUrl + "/" + invitationId).andExpect(status().isNoContent());
        postAs(maria, "/api/invitations/accept", json("token", token)).andExpect(status().isNotFound());
    }

    // -------------------------------------------------------------- membros

    @Test
    void membroRemovidoPerdeOAcessoNaHora() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.DEVELOPER);
        getAs(maria, projectsUrl(arthur.organizationId())).andExpect(status().isOk());

        deleteAs(arthur, membersUrl + "/" + maria.userId()).andExpect(status().isNoContent());
        getAs(maria, projectsUrl(arthur.organizationId())).andExpect(status().isNotFound());
    }

    @Test
    void membroPodeSairDaOrganizacao() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);

        deleteAs(maria, membersUrl + "/" + maria.userId()).andExpect(status().isNoContent());
        getAs(maria, membersUrl).andExpect(status().isNotFound());
    }

    @Test
    void ultimoOwnerNaoPodeSairNemSerRebaixado() throws Exception {
        deleteAs(arthur, membersUrl + "/" + arthur.userId()).andExpect(status().isConflict());
        patchAs(arthur, membersUrl + "/" + arthur.userId(), json("role", "ADMIN"))
                .andExpect(status().isConflict());
    }

    @Test
    void ownerTransferePropriedadeEDepoisPodeSeRebaixar() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.ADMIN);

        patchAs(arthur, membersUrl + "/" + maria.userId(), json("role", "OWNER")).andExpect(status().isOk());
        patchAs(arthur, membersUrl + "/" + arthur.userId(), json("role", "ADMIN")).andExpect(status().isOk());

        // Agora Arthur é ADMIN e não pode mais mexer na Maria (OWNER).
        patchAs(arthur, membersUrl + "/" + maria.userId(), json("role", "VIEWER"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminNaoMexeEmOwnerNemSePromoveAOwner() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.ADMIN);

        patchAs(maria, membersUrl + "/" + arthur.userId(), json("role", "VIEWER")).andExpect(status().isForbidden());
        deleteAs(maria, membersUrl + "/" + arthur.userId()).andExpect(status().isForbidden());
        patchAs(maria, membersUrl + "/" + maria.userId(), json("role", "OWNER")).andExpect(status().isForbidden());
    }

    @Test
    void listaDeMembrosMostraPapeisEEhFechadaParaQuemEstaFora() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);

        getAs(maria, membersUrl)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        getAs(joao, membersUrl).andExpect(status().isNotFound());
    }

    @Test
    void papelInvalidoNoCorpoRetorna400() throws Exception {
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);

        patchAs(arthur, membersUrl + "/" + maria.userId(), json("role", "SUPERADMIN"))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------ utilidades

    private String invite(Account inviter, String email, Role role) throws Exception {
        String response = body(postAs(inviter, "/api/organizations/" + inviter.organizationId() + "/invitations",
                json("email", email, "role", role.name()))
                .andExpect(status().isCreated()));
        return JsonPath.read(response, "$.token");
    }
}
