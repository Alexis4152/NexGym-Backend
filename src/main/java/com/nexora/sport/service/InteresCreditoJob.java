package com.nexora.sport.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Carga cada hora los intereses por deuda que ya se cumplieron (tambien se cargan al vender o cobrar). */
@Component
public class InteresCreditoJob {

    private static final Logger log = LoggerFactory.getLogger(InteresCreditoJob.class);

    private final CreditoService creditoService;

    public InteresCreditoJob(CreditoService creditoService) {
        this.creditoService = creditoService;
    }

    @Scheduled(initialDelay = 2 * 60_000, fixedRate = 60 * 60_000)
    public void cargar() {
        for (Long alumnoId : creditoService.alumnosConInteresPorDeuda()) {
            try {
                creditoService.actualizarIntereses(alumnoId);
            } catch (Exception e) {
                // Un alumno con problema no detiene a los demas; se reintenta en la siguiente hora.
                log.error("No se pudo cargar el interes del alumno {}: {}", alumnoId, e.getMessage());
            }
        }
    }
}
