package com.nexora.sport.service;

import com.nexora.sport.model.CajaRegistradora;
import com.nexora.sport.model.Centro;
import com.nexora.sport.model.CorteCaja;
import com.nexora.sport.repository.CajaRegistradoraRepository;
import com.nexora.sport.repository.CorteCajaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * Fin de dia de las cajas (homologado con DemoPV#CashDayCloseService). Cada caja reporta, en un
 * solo correo con un solo Excel, sus cortes desde su ultimo fin de dia (los traspasos del dia mas
 * el corte final) y queda bloqueada hasta el dia siguiente.
 *  - terminarDia: lo dispara el boton "Corte de fin de dia" de una caja.
 *  - finDiaProgramado: lo dispara el cierre automatico del centro, a su hora -- reporta las cajas
 *    con cortes sin reportar y vuelve a abrir todas.
 * Si el centro no tiene cierre automatico, una caja bloqueada se reabre sola al cambiar de dia
 * (ver estaCerradaPorDia).
 */
@Service
public class CierreDiaCajaService {

    private static final Logger log = LoggerFactory.getLogger(CierreDiaCajaService.class);

    private final CajaRegistradoraRepository cajaRepository;
    private final CorteCajaRepository corteRepository;
    private final ReporteCajaExcelService excelService;
    private final DestinatariosReporteCajaService destinatariosService;
    private final MailService mailService;
    private final BloqueoFilas bloqueoFilas;

    public CierreDiaCajaService(CajaRegistradoraRepository cajaRepository, CorteCajaRepository corteRepository,
                                ReporteCajaExcelService excelService, DestinatariosReporteCajaService destinatariosService,
                                MailService mailService, BloqueoFilas bloqueoFilas) {
        this.cajaRepository = cajaRepository;
        this.corteRepository = corteRepository;
        this.excelService = excelService;
        this.destinatariosService = destinatariosService;
        this.mailService = mailService;
        this.bloqueoFilas = bloqueoFilas;
    }

    /** true si la caja hizo su fin de dia y todavia no se reabre (ni por el programado ni por cambio de dia). */
    public static boolean estaCerradaPorDia(CajaRegistradora c) {
        return c.isFinDia() && c.getUltimoFinDiaEn() != null
                && !c.getUltimoFinDiaEn().toLocalDate().isBefore(LocalDate.now());
    }

    /**
     * Fin de dia de una caja: manda el reporte de sus cortes desde su ultimo fin de dia (o desde
     * el inicio del dia, la primera vez) y la bloquea. Corre en la misma transaccion que el
     * cierre del corte final, asi que ese corte ya va incluido.
     */
    @Transactional
    public int terminarDia(Long cajaId) {
        CajaRegistradora caja = bloqueoFilas.bloquear(CajaRegistradora.class, cajaId, "Caja no encontrada");
        List<CorteCaja> cortes = sinReportar(caja);
        caja.setUltimoFinDiaEn(LocalDateTime.now());
        caja.setFinDia(true);
        cajaRepository.save(caja);
        enviar(caja, cortes);
        return cortes.size();
    }

    /** Al llegar la hora de cierre automatico del centro (despues de cerrar los cortes abiertos). */
    @Transactional
    public void finDiaProgramado(Centro centro) {
        for (CajaRegistradora caja : cajaRepository.findByCentroIdOrderByIdAsc(centro.getId())) {
            try {
                List<CorteCaja> cortes = sinReportar(caja);
                if (!cortes.isEmpty()) {
                    enviar(caja, cortes);
                    caja.setUltimoFinDiaEn(LocalDateTime.now());
                }
                caja.setFinDia(false);
                cajaRepository.save(caja);
            } catch (RuntimeException e) {
                log.error("Fin de dia programado: no se pudo procesar la caja #{}: {}", caja.getId(), e.getMessage());
            }
        }
    }

    private List<CorteCaja> sinReportar(CajaRegistradora caja) {
        LocalDateTime desde = caja.getUltimoFinDiaEn() != null ? caja.getUltimoFinDiaEn() : LocalDate.now().atStartOfDay();
        return corteRepository.cerradosDesde(caja.getId(), desde);
    }

    // El Excel y los correos se arman aqui (dentro de la transaccion: lee relaciones LAZY); el
    // envio en si es asincrono y "best effort" (MailService).
    private void enviar(CajaRegistradora caja, List<CorteCaja> cortes) {
        if (cortes.isEmpty()) return;
        Centro centro = caja.getCentro();
        byte[] excel;
        try {
            excel = excelService.generar(centro.getNombre(), cortes);
        } catch (RuntimeException e) {
            log.error("No se pudo generar el reporte de fin de dia de {} / {}: {}", centro.getNombre(), caja.getNombre(), e.getMessage());
            return;
        }
        Set<String> para = destinatariosService.correos(centro);
        String sucursal = caja.getSucursal() != null ? " (" + caja.getSucursal().getNombre() + ")" : "";
        String asunto = "Corte de fin de día — " + caja.getNombre() + sucursal + " · " + centro.getNombre();
        String cuerpo = "Se hizo el corte de fin de día de " + caja.getNombre() + sucursal + " en " + centro.getNombre() + ".\n"
                + "Incluye " + cortes.size() + " corte(s) del día (traspasos y corte final).\n\n"
                + "Adjuntamos el reporte detallado en Excel.";
        String archivo = "fin-de-dia-" + caja.getNombre().replaceAll("[^A-Za-z0-9_-]+", "-") + "-" + LocalDate.now() + ".xlsx";
        MailService.Remitente remitente = MailService.Remitente.de(centro);
        for (String email : para) {
            mailService.enviarConAdjunto(remitente, email, asunto, cuerpo, archivo, excel);
        }
        log.info("Reporte de fin de dia de {} / {} ({} corte(s)) enviado a {} destinatario(s)",
                centro.getNombre(), caja.getNombre(), cortes.size(), para.size());
    }
}
