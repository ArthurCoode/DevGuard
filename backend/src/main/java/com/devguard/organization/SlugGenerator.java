package com.devguard.organization;

import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * Transforma um nome em identificador para URL:
 * "Foco Tecnologia & Cia" -> "foco-tecnologia-cia".
 */
@Component
public class SlugGenerator {

    private static final int MAX_BASE_LENGTH = 60;

    private final OrganizationRepository organizationRepository;

    public SlugGenerator(OrganizationRepository organizationRepository) {
        this.organizationRepository = organizationRepository;
    }

    public String uniqueOrganizationSlug(String name) {
        return unique(name, organizationRepository::existsBySlug);
    }

    /**
     * Versão genérica: quem chama diz o que é "já existe" para o seu caso
     * (slug de organização é único global; slug de projeto, só dentro da
     * organização). Predicate<String> é uma função String -> boolean.
     */
    public static String unique(String name, Predicate<String> alreadyExists) {
        String base = slugify(name);
        String candidate = base;
        // Se já existir, acrescenta um sufixo curto aleatório: "foco-3f9a".
        while (alreadyExists.test(candidate)) {
            candidate = base + "-" + Integer.toHexString(ThreadLocalRandom.current().nextInt(0x1000, 0x10000));
        }
        return candidate;
    }

    public static String slugify(String input) {
        // NFD separa a letra do acento ("ã" vira "a" + "~"); depois removemos os acentos.
        String withoutAccents = Normalizer.normalize(input, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        String slug = withoutAccents.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (slug.length() > MAX_BASE_LENGTH) {
            slug = slug.substring(0, MAX_BASE_LENGTH).replaceAll("-+$", "");
        }
        return slug.isEmpty() ? "org" : slug;
    }
}
