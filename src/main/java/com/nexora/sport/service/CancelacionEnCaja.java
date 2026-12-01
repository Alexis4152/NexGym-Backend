package com.nexora.sport.service;

import com.nexora.sport.model.CorteCaja;
import com.nexora.sport.model.EstadoCorteCaja;
import com.nexora.sport.model.MetodoPago;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.CorteCajaRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Lo que pasa con la caja al cancelar algo cobrado en un corte (una venta de la tienda o un pago
 * de membresia). Homologado con DemoPV (cancelar en turno abierto / devolver en turno cerrado):
 *
 *  - Turno ABIERTO: el cobro deja de contar en ese turno. Un cajero solo cancela cobros de su
 *    propio turno (un administrador de esa sucursal, cualquiera), y en efectivo la caja tiene que
 *    tener todavia ese dinero: si ya se retiro o se gasto, cancelarlo dejaria el esperado mal.
 *  - Turno CERRADO: su corte ya no cambia. En efectivo, el dinero sale de la caja de quien
 *    cancela (necesita su corte abierto) como una DEVOLUCION; con tarjeta o transferencia no sale
 *    efectivo y solo queda informado en el turno de quien cancelo.
 *
 * Se llama ANTES de marcar el cobro como cancelado, dentro de la misma transaccion: si algo no
 * procede, se lanza la excepcion y no se cancela nada.
 */
@Component
public class CancelacionEnCaja {

    private final CorteCajaRepository corteRepository;
    private final MovimientoEfectivoService movimientoService;
    private final CalculadoraCorte calculadora;
    private final BloqueoFilas bloqueoFilas;

    public CancelacionEnCaja(CorteCajaRepository corteRepository, MovimientoEfectivoService movimientoService,
                             CalculadoraCorte calculadora, BloqueoFilas bloqueoFilas) {
        this.corteRepository = corteRepository;
        this.movimientoService = movimientoService;
        this.calculadora = calculadora;
        this.bloqueoFilas = bloqueoFilas;
    }

    /**
     * @param corte    corte donde se cobro (null: cobro sin caja, no toca ningun efectivo)
     * @param concepto descripcion de la devolucion si sale efectivo (p. ej. "Devolución venta #12")
     */
    public void aplicar(CorteCaja corte, MetodoPago metodo, BigDecimal monto, String concepto, Usuario actor,
                        Long ventaId, Long pagoMembresiaId) {
        if (corte == null || monto == null || monto.signum() <= 0) return;
        CorteCaja c = bloqueoFilas.bloquear(CorteCaja.class, corte.getId(), "Corte de caja no encontrado");
        boolean efectivo = metodo == MetodoPago.EFECTIVO;

        if (c.getEstado() == EstadoCorteCaja.ABIERTO) {
            boolean propio = c.getUsuario().getId().equals(actor.getId());
            if (!propio && !movimientoService.esAdminDelCorte(c, actor)) {
                throw new IllegalStateException("Solo puedes cancelar cobros de tu propio turno. Pídeselo a "
                        + c.getUsuario().getNombre() + " o a un administrador.");
            }
            if (efectivo && calculadora.efectivoEsperado(c).compareTo(monto) < 0) {
                throw new IllegalStateException("La caja de ese turno ya no tiene ese efectivo (se retiró o se gastó). "
                        + "No se puede cancelar.");
            }
            return;
        }

        if (!efectivo) return;
        CorteCaja mio = corteRepository.findFirstByUsuarioIdAndEstado(actor.getId(), EstadoCorteCaja.ABIERTO)
                .orElseThrow(() -> new IllegalStateException("El turno de ese cobro ya se cerró: el efectivo se le devuelve "
                        + "al cliente de tu caja. Abre tu corte de caja para poder cancelarlo."));
        movimientoService.registrarDevolucion(mio, monto, concepto, actor, ventaId, pagoMembresiaId);
    }
}
