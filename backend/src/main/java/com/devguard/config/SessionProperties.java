package com.devguard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "devguard.session")
public record SessionProperties(
        Duration refreshTokenTtl
) {
}
