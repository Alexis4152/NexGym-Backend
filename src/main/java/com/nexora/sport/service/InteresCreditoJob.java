package com.nexora.sport.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Set;

/** Carga cada hora los intereses por deuda y la mora del credito a plazo que ya se cumplieron
 * (tambien se cargan al vender o cobrar). */
@Component
public class InteresCreditoJob {

    private static final Logger log = LoggerFactory.getLogger(InteresCreditoJob.class);

    private final CreditoService creditoService;

    public InteresCreditoJob(CreditoService creditoService) {
        this.creditoService = creditoService;
    }

    @Scheduled(initialDelay = 2 * 60_000, fixedRate = 60 * 60_000)
    public void cargar() {
        Set<Long> alumnos = new LinkedHashSet<>(creditoService.alumnosConInteresPorDeuda());
        alumnos.addAll(creditoService.alumnosConCreditoPlazo());
        for (Long alumnoId : alumnos) {
            try {
                creditoService.actualizarIntereses(alumnoId); // corre interes por deuda Y mora del credito a plazo
            } catch (Exception e) {
                // Un alumno con problema no detiene a los demas; se reintenta en la siguiente hora.
                log.error("No se pudo cargar el interes/mora del alumno {}: {}", alumnoId, e.getMessage());
            }
        }
    }
}
