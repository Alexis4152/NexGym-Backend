package com.nexora.sport.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cada hora borra los refresh tokens y códigos de recuperación de contraseña ya vencidos:
 * nadie los vuelve a leer y, sin esto, refresh_tokens y password_reset_tokens crecen sin
 * límite (igual que el TokenPurgeJob de DemoPV).
 */
@Component
public class TokenPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(TokenPurgeJob.class);

    private final AuthService authService;

    public TokenPurgeJob(AuthService authService) {
        this.authService = authService;
    }

    @Scheduled(fixedRate = 60 * 60_000)
    public void purgar() {
        int borrados = authService.purgarTokensVencidos();
        if (borrados > 0) {
            log.info("Purga de tokens vencidos: {} fila(s) borrada(s)", borrados);
        }
    }
}
