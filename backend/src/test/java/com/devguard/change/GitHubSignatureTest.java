package com.devguard.change;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class GitHubSignatureTest {

    /** Exemplo da documentação do GitHub ("Validating webhook deliveries"). */
    @Test
    void bateComOExemploOficialDoGitHub() {
        byte[] body = "Hello, World!".getBytes(StandardCharsets.UTF_8);
        String header = "sha256=757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e17";
        assertThat(GitHubSignature.sign(body, "It's a Secret to Everybody")).isEqualTo(header);
        assertThat(GitHubSignature.isValid(body, header, "It's a Secret to Everybody")).isTrue();
    }

    @Test
    void recusaAssinaturaErradaCorpoAlteradoOuCabecalhoAusente() {
        byte[] body = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        String header = GitHubSignature.sign(body, "segredo");
        assertThat(GitHubSignature.isValid(body, header, "outro-segredo")).isFalse();
        assertThat(GitHubSignature.isValid("{\"a\": 1}".getBytes(StandardCharsets.UTF_8), header, "segredo")).isFalse();
        assertThat(GitHubSignature.isValid(body, null, "segredo")).isFalse();
        assertThat(GitHubSignature.isValid(body, header.replace("sha256=", "sha1="), "segredo")).isFalse();
        assertThat(GitHubSignature.isValid(body, header, "")).isFalse();
    }
}
