package com.devguard.shared.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Criptografa segredos que a DevGuard PRECISA ler de volta (spec 14.2).
 *
 * HASH x CRIPTOGRAFIA — por que aqui não é hash, como nas senhas de login?
 * A senha de login só precisa ser CONFERIDA: guardamos o hash e comparamos.
 * Já a senha do banco do cliente precisa ser USADA para conectar — temos que
 * recuperar o texto original. Isso exige criptografia reversível, com chave.
 *
 * AES-256-GCM:
 *  - AES com chave de 256 bits: o padrão da indústria;
 *  - GCM é "autenticado": além de esconder, detecta adulteração. Se alguém
 *    mexer em um byte do texto cifrado no banco, a decifragem FALHA em vez de
 *    devolver lixo silenciosamente;
 *  - IV (nonce) aleatório de 12 bytes a cada cifragem: a mesma senha cifrada
 *    duas vezes gera textos diferentes, e ninguém percebe senhas repetidas.
 *
 * AAD ("dado associado"): um texto que NÃO é cifrado, mas entra na
 * autenticação. Usamos o id da fonte de dados. Assim, se alguém com acesso
 * ao banco copiar o segredo de uma fonte para outra (de outra empresa!),
 * a decifragem falha: o segredo só "abre" na linha onde foi criado.
 *
 * FORMATO: "v1:" + base64(IV + texto cifrado + tag). O prefixo de versão
 * permite trocar de chave ou algoritmo no futuro sem quebrar o que já existe.
 *
 * A CHAVE vem de variável de ambiente (DEVGUARD_SECRETS_KEY), nunca do banco:
 * quem rouba só o backup do banco não consegue ler as senhas.
 */
@Component
public class SecretCipher {

    private static final String VERSION = "v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(@Value("${devguard.secrets.encryption-key}") String base64Key) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64Key);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("devguard.secrets.encryption-key precisa estar em Base64.", e);
        }
        if (bytes.length != 32) {
            // Falhar AO SUBIR é melhor que descobrir em produção, na primeira senha.
            throw new IllegalStateException("devguard.secrets.encryption-key precisa ter 32 bytes (256 bits); tem "
                    + bytes.length + ".");
        }
        this.key = new SecretKeySpec(bytes, "AES");
    }

    public String encrypt(String plaintext, String associatedData) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] packed = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
            return VERSION + Base64.getEncoder().encodeToString(packed);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Falha ao criptografar segredo.", e);
        }
    }

    public String decrypt(String stored, String associatedData) {
        if (stored == null || !stored.startsWith(VERSION)) {
            throw new IllegalArgumentException("Formato de segredo desconhecido.");
        }
        try {
            byte[] packed = Base64.getDecoder().decode(stored.substring(VERSION.length()));
            ByteBuffer buffer = ByteBuffer.wrap(packed);
            byte[] iv = new byte[IV_BYTES];
            buffer.get(iv);
            byte[] encrypted = new byte[buffer.remaining()];
            buffer.get(encrypted);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            throw new IllegalStateException("Segredo adulterado, chave errada ou segredo de outro registro.", e);
        } catch (GeneralSecurityException | IllegalArgumentException | java.nio.BufferUnderflowException e) {
            throw new IllegalStateException("Falha ao descriptografar segredo.", e);
        }
    }
}
