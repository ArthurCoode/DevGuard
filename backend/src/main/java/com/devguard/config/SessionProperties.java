package com.devguard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** Bloco "devguard.session" do application.yaml. */
@ConfigurationProperties(prefix = "devguard.session")
public record SessionProperties(
        Duration refreshTokenTtl
) {
}
