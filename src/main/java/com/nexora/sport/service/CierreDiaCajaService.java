package com.nexora.sport.service;

import com.nexora.sport.model.CajaRegistradora;
import com.nexora.sport.model.Centro;
import com.nexora.sport.model.CorteCaja;
import com.nexora.sport.model.ReporteFinDia;
import com.nexora.sport.repository.CajaRegistradoraRepository;
import com.nexora.sport.repository.CorteCajaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Fin de dia de las cajas (homologado con DemoPV#CashDayCloseService). Cada caja reporta, en un
 * solo correo con un solo Excel, sus cortes desde su ultimo fin de dia (los traspasos del dia mas
 * el corte final) y queda bloqueada hasta el dia siguiente. El reporte se guarda y se reintenta
 * si el correo falla (ReporteFinDiaService).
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
    private final ReporteFinDiaService reporteService;
    private final BloqueoFilas bloqueoFilas;

    public CierreDiaCajaService(CajaRegistradoraRepository cajaRepository, CorteCajaRepository corteRepository,
                                ReporteFinDiaService reporteService, BloqueoFilas bloqueoFilas) {
        this.cajaRepository = cajaRepository;
        this.corteRepository = corteRepository;
        this.reporteService = reporteService;
        this.bloqueoFilas = bloqueoFilas;
    }

    /** true si la caja hizo su fin de dia y todavia no se reabre (ni por el programado ni por cambio de dia). */
    public static boolean estaCerradaPorDia(CajaRegistradora c) {
        return c.isFinDia() && c.getUltimoFinDiaEn() != null
                && LocalDateTime.now().isBefore(HorarioCierreCaja.reabreEn(c.getUltimoFinDiaEn()));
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
        enviar(caja, cortes, ReporteFinDia.Disparo.MANUAL);
        return cortes.size();
    }

    /**
     * Al llegar la hora de cierre automatico del centro (despues de cerrar los cortes abiertos).
     * La ventana la decide el job: {@code inicioDiaNegocio} es el arranque del dia que se reporta
     * (si el cierre es de madrugada, es el dia ANTERIOR) y {@code hasta} es el momento del cierre
     * (techo, para no incluir cortes del dia nuevo).
     */
    @Transactional
    public void finDiaProgramado(Centro centro, LocalDateTime inicioDiaNegocio, LocalDateTime hasta) {
        for (CajaRegistradora caja : cajaRepository.findByCentroIdOrderByIdAsc(centro.getId())) {
            try {
                // Piso = el mas reciente entre el inicio del dia de negocio y el ultimo reporte de la
                // caja (asi no se reenvia lo que ya salio en un fin de dia manual hecho esa noche).
                LocalDateTime desde = caja.getUltimoFinDiaEn() != null && caja.getUltimoFinDiaEn().isAfter(inicioDiaNegocio)
                        ? caja.getUltimoFinDiaEn() : inicioDiaNegocio;
                List<CorteCaja> cortes = corteRepository.cerradosEntre(caja.getId(), desde, hasta);
                if (!cortes.isEmpty()) {
                    enviar(caja, cortes, ReporteFinDia.Disparo.PROGRAMADO);
                    caja.setUltimoFinDiaEn(hasta);
                }
                caja.setFinDia(false);
                cajaRepository.save(caja);
            } catch (RuntimeException e) {
                log.error("Fin de dia programado: no se pudo procesar la caja #{}: {}", caja.getId(), e.getMessage());
            }
        }
    }

    private List<CorteCaja> sinReportar(CajaRegistradora caja) {
        // La primera vez, desde el inicio del dia de negocio: un fin de dia de madrugada incluye la noche anterior.
        LocalDateTime desde = caja.getUltimoFinDiaEn() != null ? caja.getUltimoFinDiaEn()
                : HorarioCierreCaja.inicioDiaNegocio(LocalDateTime.now());
        return corteRepository.cerradosDesde(caja.getId(), desde);
    }

    // El reporte se guarda (con sus cortes ligados) y el correo sale al confirmar la transaccion,
    // con reintentos si falla: ver ReporteFinDiaService.
    private void enviar(CajaRegistradora caja, List<CorteCaja> cortes, ReporteFinDia.Disparo disparo) {
        if (cortes.isEmpty()) return;
        ReporteFinDia reporte = reporteService.crear(caja, cortes, disparo);
        log.info("Reporte de fin de dia #{} de {} / {} ({} corte(s)) guardado; se envia al confirmar",
                reporte.getId(), caja.getCentro().getNombre(), caja.getNombre(), cortes.size());
    }
}