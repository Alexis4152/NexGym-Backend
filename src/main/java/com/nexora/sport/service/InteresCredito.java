package com.nexora.sport.service;

import com.nexora.sport.model.MovimientoCredito;
import com.nexora.sport.model.TipoMovimientoCredito;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Calculo del interes de los creditos (sin base de datos, para poder probarlo).
 *
 *  - Por compra: un % sobre lo que queda a credito (total - lo que deja).
 *  - Por deuda: un % cada N dias, solo sobre las compras que llevan TODO ese periodo sin pagarse.
 *    Nunca se cobra interes sobre interes. Los pagos cubren primero intereses y luego las compras
 *    mas viejas.
 */
final class InteresCredito {

    /** Un cargo de interes por deuda: cuanto, sobre que base y la fecha en que se cumplio el periodo. */
    record Cargo(BigDecimal monto, BigDecimal base, LocalDateTime fecha) {}

    private InteresCredito() {}

    static BigDecimal porcentaje(BigDecimal base, BigDecimal porcentaje) {
        if (porcentaje == null || porcentaje.signum() <= 0 || base == null || base.signum() <= 0) return BigDecimal.ZERO;
        return base.multiply(porcentaje).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    /**
     * Intereses por deuda que ya se cumplieron y faltan por cargar.
     *
     * @param movimientos movimientos del alumno, del mas viejo al mas nuevo, CON los cancelados (un
     *                    interes perdonado no se vuelve a cobrar)
     * @param activoDesde desde cuando aplica la configuracion actual: antes no se cobra nada
     */
    static List<Cargo> pendientes(List<MovimientoCredito> movimientos, BigDecimal porcentaje, int dias,
                                  LocalDateTime activoDesde, LocalDateTime ahora) {
        List<Cargo> cargos = new ArrayList<>();
        if (porcentaje == null || porcentaje.signum() <= 0 || dias <= 0 || activoDesde == null) return cargos;
        LocalDateTime inicio = activoDesde;
        LocalDateTime inicioDeuda = null;
        BigDecimal saldo = BigDecimal.ZERO;
        for (MovimientoCredito m : movimientos) {
            if (esInteresDeDeuda(m) && m.getCreatedAt().isAfter(inicio)) inicio = m.getCreatedAt();
            if (m.isCancelado()) continue;
            boolean debia = saldo.signum() > 0;
            saldo = m.getTipo() == TipoMovimientoCredito.ABONO ? saldo.subtract(m.getMonto()) : saldo.add(m.getMonto());
            if (!debia && saldo.signum() > 0) inicioDeuda = m.getCreatedAt();
        }
        if (inicioDeuda == null || saldo.signum() <= 0) return cargos;
        if (inicioDeuda.isAfter(inicio)) inicio = inicioDeuda;
        LocalDateTime fin = inicio.plusDays(dias);
        while (!fin.isAfter(ahora)) {
            BigDecimal base = comprasViejasSinPagar(movimientos, inicio, fin);
            BigDecimal interes = porcentaje(base, porcentaje);
            if (interes.signum() > 0) cargos.add(new Cargo(interes, base, fin));
            inicio = fin;
            fin = inicio.plusDays(dias);
        }
        return cargos;
    }

    private static boolean esInteresDeDeuda(MovimientoCredito m) {
        return m.getTipo() == TipoMovimientoCredito.INTERES && m.getVentaId() == null && m.getPagoMembresiaId() == null;
    }

    /** Compras hechas hasta {@code inicio} que en {@code fin} siguen sin pagarse. */
    private static BigDecimal comprasViejasSinPagar(List<MovimientoCredito> movimientos, LocalDateTime inicio, LocalDateTime fin) {
        BigDecimal interes = BigDecimal.ZERO, viejas = BigDecimal.ZERO, nuevas = BigDecimal.ZERO, favor = BigDecimal.ZERO;
        for (MovimientoCredito m : movimientos) {
            if (m.isCancelado() || m.getCreatedAt().isAfter(fin)) continue;
            BigDecimal monto = m.getMonto();
            if (m.getTipo() == TipoMovimientoCredito.ABONO) {
                BigDecimal p = monto.min(interes);
                interes = interes.subtract(p);
                monto = monto.subtract(p);
                p = monto.min(viejas);
                viejas = viejas.subtract(p);
                monto = monto.subtract(p);
                p = monto.min(nuevas);
                nuevas = nuevas.subtract(p);
                favor = favor.add(monto.subtract(p));
                continue;
            }
            BigDecimal usado = monto.min(favor);
            favor = favor.subtract(usado);
            monto = monto.subtract(usado);
            if (m.getTipo() == TipoMovimientoCredito.INTERES) interes = interes.add(monto);
            else if (m.getCreatedAt().isAfter(inicio)) nuevas = nuevas.add(monto);
            else viejas = viejas.add(monto);
        }
        return viejas;
    }
}
