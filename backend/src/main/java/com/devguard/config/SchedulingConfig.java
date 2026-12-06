package com.devguard.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Liga o agendador do Spring: sem esta anotação, os métodos com @Scheduled
 * existem mas nunca rodam. Fica numa classe própria (e não na classe
 * principal) para ficar fácil de encontrar e, no futuro, de desligar por perfil.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
