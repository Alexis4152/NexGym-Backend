package com.nexora.sport.service;

import com.nexora.sport.model.EstadoReporteFinDia;
import com.nexora.sport.model.ReporteFinDia;
import com.nexora.sport.repository.ReporteFinDiaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Reintenta cada 5 minutos los reportes de fin de dia que no se pudieron enviar, hasta las
 * 8:00 a. m. siguientes a su creacion (minimo 3 horas); pasada esa hora quedan FALLIDO para reenviarlos a mano
 * desde el historial de cortes. Ver ReporteFinDiaService.
 */
@Component
public class ReporteFinDiaRetryJob {

    private static final Logger log = LoggerFactory.getLogger(ReporteFinDiaRetryJob.class);
    private static final int CADA_MINUTOS = 5;

    private final ReporteFinDiaRepository reporteRepository;
    private final ReporteFinDiaService reporteService;

    public ReporteFinDiaRetryJob(ReporteFinDiaRepository reporteRepository, ReporteFinDiaService reporteService) {
        this.reporteRepository = reporteRepository;
        this.reporteService = reporteService;
    }

    @Scheduled(fixedRate = CADA_MINUTOS * 60_000, initialDelay = 60_000)
    public void reintentarPendientes() {
        LocalDateTime ahora = LocalDateTime.now();
        // Margen de un minuto: el intento inicial (o el reintento anterior) cuenta como reciente.
        LocalDateTime reciente = ahora.minusMinutes(CADA_MINUTOS - 1);
        for (ReporteFinDia r : reporteRepository.findByEstadoOrderByIdAsc(EstadoReporteFinDia.PENDIENTE)) {
            try {
                if (r.getReintentarHasta() != null && ahora.isAfter(r.getReintentarHasta())) {
                    reporteService.expirar(r.getId());
                } else if (r.getUltimoIntentoEn() == null || r.getUltimoIntentoEn().isBefore(reciente)) {
                    reporteService.entregar(r.getId());
                }
            } catch (RuntimeException e) {
                log.error("Reintento del reporte de fin de dia #{} fallo: {}", r.getId(), e.getMessage());
            }
        }
    }
}
