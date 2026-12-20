package com.nexora.sport.service;

import com.nexora.sport.model.*;
import com.nexora.sport.repository.CorteCajaRepository;
import com.nexora.sport.repository.ReporteFinDiaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reportes de fin de dia de las cajas con entrega garantizada (homologado con
 * DemoPV#CashDayReportService):
 *  1. {@link #crear}: el fin de dia (boton o cierre automatico) guarda el reporte y liga sus
 *     cortes; al confirmar la transaccion se intenta el envio (ReporteFinDiaDispatcher).
 *  2. Si falla, ReporteFinDiaRetryJob reintenta cada 5 min hasta las 8:00 a. m. siguientes, y al
 *     menos 3 horas ({@link #reintentarHastaPara}); despues queda FALLIDO.
 *  3. Desde el historial de cortes, el dueño o el SUPER_ADMIN descargan el Excel ({@link #excel})
 *     y un administrador lo reenvia a todos los destinatarios ({@link #reenviar}).
 * Al reintentar solo se manda a quienes todavia no les llego (enviadoA).
 */
@Service
public class ReporteFinDiaService {

    private static final Logger log = LoggerFactory.getLogger(ReporteFinDiaService.class);

    /** Hora limite de los reintentos automaticos. */
    static final LocalTime LIMITE_REINTENTOS = LocalTime.of(8, 0);

    /** Tiempo minimo de reintentos, aunque la hora limite llegue antes. */
    static final java.time.Duration REINTENTOS_MINIMO = java.time.Duration.ofHours(3);

    private final ReporteFinDiaRepository reporteRepository;
    private final CorteCajaRepository corteRepository;
    private final ReporteCajaExcelService excelService;
    private final DestinatariosReporteCajaService destinatariosService;
    private final MailService mailService;
    private final BloqueoFilas bloqueoFilas;
    private final ApplicationEventPublisher eventos;
    private final String frontendUrl;

    public ReporteFinDiaService(ReporteFinDiaRepository reporteRepository, CorteCajaRepository corteRepository,
                                ReporteCajaExcelService excelService, DestinatariosReporteCajaService destinatariosService,
                                MailService mailService, BloqueoFilas bloqueoFilas, ApplicationEventPublisher eventos,
                                @org.springframework.beans.factory.annotation.Value("${app.frontend.url}") String frontendUrl) {
        this.reporteRepository = reporteRepository;
        this.corteRepository = corteRepository;
        this.excelService = excelService;
        this.destinatariosService = destinatariosService;
        this.mailService = mailService;
        this.bloqueoFilas = bloqueoFilas;
        this.eventos = eventos;
        this.frontendUrl = frontendUrl == null ? "" : frontendUrl.replaceAll("/+$", "");
    }

    /** Aviso para intentar el envio cuando ya se confirmo la transaccion que creo el reporte. */
    public record ReporteCreado(Long reporteId) {}

    /** Excel listo para descargar. */
    public record Archivo(String nombre, byte[] contenido) {}

    /** Guarda el reporte de fin de dia de una caja, liga sus cortes y programa el envio. */
    @Transactional
    public ReporteFinDia crear(CajaRegistradora caja, List<CorteCaja> cortes, ReporteFinDia.Disparo disparo) {
        ReporteFinDia r = new ReporteFinDia();
        r.setCentro(caja.getCentro());
        r.setCajaRegistradora(caja);
        r.setDisparo(disparo);
        r.setReintentarHasta(reintentarHastaPara(LocalDateTime.now()));
        ReporteFinDia guardado = reporteRepository.save(r);
        for (CorteCaja c : cortes) {
            c.setReporteFinDia(guardado);
            corteRepository.save(c);
        }
        eventos.publishEvent(new ReporteCreado(guardado.getId()));
        return guardado;
    }

    /** Intento automatico (el inicial o un reintento): solo si sigue pendiente y solo a quienes les falta. */
    @Transactional
    public void entregar(Long reporteId) {
        ReporteFinDia r = bloqueoFilas.bloquear(ReporteFinDia.class, reporteId, "Reporte no encontrado");
        if (r.getEstado() != EstadoReporteFinDia.PENDIENTE) return;
        enviar(r, false);
    }

    /** Marca como fallido un reporte que llego a su hora limite sin enviarse. */
    @Transactional
    public void expirar(Long reporteId) {
        ReporteFinDia r = bloqueoFilas.bloquear(ReporteFinDia.class, reporteId, "Reporte no encontrado");
        if (r.getEstado() != EstadoReporteFinDia.PENDIENTE) return;
        r.setEstado(EstadoReporteFinDia.FALLIDO);
        reporteRepository.save(r);
        log.warn("Reporte de fin de dia #{} sin enviar despues de {} intento(s): {}", r.getId(), r.getIntentos(), r.getUltimoError());
    }

    /**
     * Reenvio manual desde el historial: a TODOS los destinatarios, aunque ya se hubiera
     * enviado. Si el corte es de antes de que se guardaran los reportes, primero arma el de su
     * caja y dia ({@link #cortesAnteriores}).
     *
     * @param corte ya validado contra el alcance y el nivel de quien reenvia
     */
    @Transactional
    public ReporteFinDia reenviar(CorteCaja corte) {
        ReporteFinDia r;
        if (corte.getReporteFinDia() != null) {
            r = bloqueoFilas.bloquear(ReporteFinDia.class, corte.getReporteFinDia().getId(), "Reporte no encontrado");
        } else {
            List<CorteCaja> cortes = cortesAnteriores(corte);
            r = new ReporteFinDia();
            r.setCentro(corte.getCentro());
            r.setCajaRegistradora(corte.getCajaRegistradora());
            r.setDisparo(ReporteFinDia.Disparo.REENVIO);
            r.setReintentarHasta(reintentarHastaPara(LocalDateTime.now()));
            r = reporteRepository.save(r);
            for (CorteCaja c : cortes) {
                c.setReporteFinDia(r);
                corteRepository.save(c);
            }
        }
        return enviar(r, true);
    }

    /** El Excel del reporte de fin de dia de un corte (el mismo que se manda por correo). */
    @Transactional(readOnly = true)
    public Archivo excel(CorteCaja corte) {
        ReporteFinDia r = corte.getReporteFinDia();
        List<CorteCaja> cortes;
        LocalDate dia;
        if (r != null) {
            cortes = corteRepository.findByReporteFinDiaIdOrderByCerradoEnAsc(r.getId());
            dia = HorarioCierreCaja.diaNegocio(r.getCreatedAt());
        } else {
            cortes = cortesAnteriores(corte);
            dia = corte.getCerradoEn().toLocalDate();
        }
        Centro centro = corte.getCentro();
        return new Archivo(nombreArchivo(corte.getCajaRegistradora(), dia), excelService.generar(centro.getNombre(), cortes));
    }

    // ------------------------------------------------------------------ envio

    private ReporteFinDia enviar(ReporteFinDia r, boolean manual) {
        LocalDateTime ahora = LocalDateTime.now();
        r.setIntentos(r.getIntentos() + 1);
        r.setUltimoIntentoEn(ahora);

        Set<String> yaEnviados = manual ? new LinkedHashSet<>() : separar(r.getEnviadoA());
        String error = null;
        try {
            List<CorteCaja> cortes = corteRepository.findByReporteFinDiaIdOrderByCerradoEnAsc(r.getId());
            if (cortes.isEmpty()) throw new IllegalStateException("El reporte no tiene cortes");
            Centro centro = r.getCentro();
            CajaRegistradora caja = r.getCajaRegistradora();
            Set<String> para = destinatariosService.correos(centro);
            if (para.isEmpty()) throw new IllegalStateException("El centro no tiene destinatarios para el reporte de caja");

            byte[] excel = excelService.generar(centro.getNombre(), cortes);
            String sucursal = caja != null && caja.getSucursal() != null ? " (" + caja.getSucursal().getNombre() + ")" : "";
            String nombreCaja = caja != null ? caja.getNombre() : "Caja";
            String asunto = "Corte de fin de día — " + nombreCaja + sucursal + " · " + centro.getNombre();
            String cuerpo = "Se hizo el corte de fin de día de " + nombreCaja + sucursal + " en " + centro.getNombre() + ".\n"
                    + "Incluye " + cortes.size() + " corte(s) del día (traspasos y corte final).\n\n"
                    + "Adjuntamos el reporte detallado en Excel.";
            CorreoPlantilla.Marca marca = CorreoPlantilla.Marca.de(centro, frontendUrl);
            String html = CorreoPlantilla.documento(marca, "Corte de fin de día",
                    "Reporte de fin de día de " + nombreCaja + " en " + centro.getNombre(),
                    CorreoPlantilla.parrafo("Se hizo el corte de fin de día de <b>" + CorreoPlantilla.esc(nombreCaja + sucursal)
                        + "</b> en <b>" + CorreoPlantilla.esc(centro.getNombre()) + "</b>.")
                    + CorreoPlantilla.parrafo("Incluye <b>" + cortes.size() + "</b> corte(s) del día (traspasos y corte final).")
                    + CorreoPlantilla.parrafo("Adjuntamos el reporte detallado en Excel."));
            String archivo = nombreArchivo(caja, HorarioCierreCaja.diaNegocio(r.getCreatedAt()));
            MailService.Remitente remitente = MailService.Remitente.de(centro);
            for (String email : para) {
                if (yaEnviados.contains(email)) continue;
                try {
                    mailService.enviarConAdjuntoSync(remitente, email, asunto, cuerpo, html, archivo, excel);
                    yaEnviados.add(email);
                } catch (RuntimeException e) {
                    error = email + ": " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                }
            }
            if (error == null && !yaEnviados.containsAll(para)) error = "No se envió a todos los destinatarios";
        } catch (RuntimeException e) {
            error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
        }

        r.setEnviadoA(yaEnviados.isEmpty() ? null : String.join(",", yaEnviados));
        r.setUltimoError(error != null && error.length() > 1000 ? error.substring(0, 1000) : error);
        if (error == null) {
            r.setEstado(EstadoReporteFinDia.ENVIADO);
            r.setEnviadoEn(ahora);
            if (manual) r.setReenviadoEn(ahora); // el historial lo muestra como "Reenviado"
        } else if (r.getReintentarHasta() == null || ahora.isAfter(r.getReintentarHasta())) {
            // Fuera de la ventana de reintentos: un reenvio manual fallido no reactiva los automaticos.
            r.setEstado(EstadoReporteFinDia.FALLIDO);
        } else {
            r.setEstado(EstadoReporteFinDia.PENDIENTE);
        }
        log.info("Reporte de fin de dia #{}: intento {} -> {}{}", r.getId(), r.getIntentos(), r.getEstado(),
                error != null ? " (" + error + ")" : "");
        return reporteRepository.save(r);
    }

    // ------------------------------------------------------------------ cortes anteriores

    /**
     * Cortes de antes de que se guardaran los reportes: los de la misma caja cerrados el mismo
     * dia que {@code corte} que ya pasaron por un fin de dia de esa caja.
     */
    private List<CorteCaja> cortesAnteriores(CorteCaja corte) {
        if (corte.getEstado() != EstadoCorteCaja.CERRADO || corte.getCerradoEn() == null) {
            throw new IllegalStateException("El corte sigue abierto: todavía no tiene reporte de fin de día");
        }
        if (!corte.isReporteFinDiaDisponible()) {
            throw new IllegalStateException("Este corte todavía no entra en un corte de fin de día");
        }
        CajaRegistradora caja = corte.getCajaRegistradora();
        LocalDateTime desde = corte.getCerradoEn().toLocalDate().atStartOfDay();
        LocalDateTime ultimoFinDia = caja.getUltimoFinDiaEn();
        return corteRepository.cerradosSinReporteEntre(caja.getId(), desde, desde.plusDays(1)).stream()
                .filter(c -> !c.getCerradoEn().isAfter(ultimoFinDia))
                .toList();
    }

    // ------------------------------------------------------------------ utilidades

    /** Hasta cuando se reintenta un reporte creado en {@code desde}: las 8:00 a. m. siguientes,
     * pero nunca menos de 3 horas (un fin de dia hecho a las 7:00 a. m. no queda con una hora). */
    static LocalDateTime reintentarHastaPara(LocalDateTime desde) {
        LocalDateTime limite = desde.toLocalDate().atTime(LIMITE_REINTENTOS);
        if (!limite.isAfter(desde)) limite = limite.plusDays(1);
        LocalDateTime minimo = desde.plus(REINTENTOS_MINIMO);
        return limite.isBefore(minimo) ? minimo : limite;
    }

    private static String nombreArchivo(CajaRegistradora caja, LocalDate dia) {
        String nombre = caja != null ? caja.getNombre() : "caja";
        return "fin-de-dia-" + nombre.replaceAll("[^A-Za-z0-9_-]+", "-") + "-" + dia + ".xlsx";
    }

    private static Set<String> separar(String csv) {
        if (csv == null || csv.isBlank()) return new LinkedHashSet<>();
        return Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
