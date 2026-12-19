package com.nexora.sport.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Primer intento de envio de un reporte de fin de dia, en segundo plano y solo DESPUES de
 * confirmar la transaccion que lo creo: si el fin de dia se revierte, no sale ningun correo.
 * Si este intento falla, lo retoma ReporteFinDiaRetryJob.
 */
@Component
public class ReporteFinDiaDispatcher {

    private static final Logger log = LoggerFactory.getLogger(ReporteFinDiaDispatcher.class);

    private final ReporteFinDiaService reporteService;

    public ReporteFinDiaDispatcher(ReporteFinDiaService reporteService) {
        this.reporteService = reporteService;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alCrearse(ReporteFinDiaService.ReporteCreado evento) {
        try {
            reporteService.entregar(evento.reporteId());
        } catch (RuntimeException e) {
            log.error("Primer envio del reporte de fin de dia #{} fallo: {}", evento.reporteId(), e.getMessage());
        }
    }
}
