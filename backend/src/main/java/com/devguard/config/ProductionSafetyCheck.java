package com.devguard.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * No perfil prod, a API se recusa a subir com os valores de desenvolvimento do application.yaml.
 * Esses valores estão no Git: quem lê o repositório conseguiria forjar logins e decifrar senhas de clientes.
 * Falhar na partida é melhor do que descobrir isso depois.
 */
@Component
@Profile("prod")
public class ProductionSafetyCheck implements InitializingBean {

    static final String DEV_JWT_SECRET = "dev-only-secret-troque-em-producao-0123456789abcdef";
    static final String DEV_SECRETS_KEY = "MVOuxCCZQaW/OzMZQay8XG/dVGGMAntVxpQN3ke3JmI=";

    private final String jwtSecret;
    private final String secretsKey;
    private final String appUrl;
    private final String apiPublicUrl;

    public ProductionSafetyCheck(@Value("${devguard.jwt.secret}") String jwtSecret,
                                 @Value("${devguard.secrets.encryption-key}") String secretsKey,
                                 @Value("${devguard.app-url}") String appUrl,
                                 @Value("${devguard.api-public-url}") String apiPublicUrl) {
        this.jwtSecret = jwtSecret;
        this.secretsKey = secretsKey;
        this.appUrl = appUrl;
        this.apiPublicUrl = apiPublicUrl;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> problems = problems(jwtSecret, secretsKey, appUrl, apiPublicUrl);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Configuração insegura para produção:\n - " + String.join("\n - ", problems));
        }
    }

    static List<String> problems(String jwtSecret, String secretsKey, String appUrl, String apiPublicUrl) {
        List<String> problems = new ArrayList<>();
        if (DEV_JWT_SECRET.equals(jwtSecret) || jwtSecret.length() < 32) {
            problems.add("DEVGUARD_JWT_SECRET está com o valor de desenvolvimento ou tem menos de 32 caracteres.");
        }
        if (DEV_SECRETS_KEY.equals(secretsKey)) {
            problems.add("DEVGUARD_SECRETS_KEY está com a chave de desenvolvimento (publicada no Git).");
        }
        if (!appUrl.startsWith("https://")) {
            problems.add("DEVGUARD_APP_URL precisa ser https:// (os links dos e-mails apontam para ela).");
        }
        if (!apiPublicUrl.startsWith("https://")) {
            problems.add("DEVGUARD_API_PUBLIC_URL precisa ser https:// (o GitHub manda o segredo do webhook para ela).");
        }
        return problems;
    }
}
