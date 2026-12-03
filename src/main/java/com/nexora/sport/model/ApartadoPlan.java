package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Reserva de un plan de membresia hecha por un cliente desde la tienda publica, pagando
 * un anticipo del 20% (tarjeta o transferencia) para apartar su lugar (seccion 41 del encargo). A
 * diferencia de Apartado (productos), esto NO descuenta ningun inventario ni cupo real:
 * solo deja folio + anticipo ya cobrado para que el staff de membresias complete el alta
 * (Membresia real) cuando el cliente se presente -- esta fila nunca crea la Membresia por
 * si sola. El pago de tarjeta es SIMULADO (no hay pasarela conectada todavia) y
 * se refleja de inmediato en Caja (CajaService#registrarIngresoDeApartadoPlan); por transferencia,
 * hasta que el centro valida que el deposito llego.
 */
@Entity
@Table(name = "apartados_plan")
@Getter
@Setter
public class ApartadoPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "plan_id", nullable = false)
    private MembresiaPlan plan;

    /** Nombre/precio del plan al momento de apartarse (el plan pudo cambiar despues). */
    @Column(name = "plan_nombre_snapshot", nullable = false, length = 100)
    private String planNombreSnapshot;

    @Column(name = "precio_plan_snapshot", nullable = false, precision = 10, scale = 2)
    private BigDecimal precioPlanSnapshot;

    @Column(name = "monto_anticipo", nullable = false, precision = 10, scale = 2)
    private BigDecimal montoAnticipo;

    @Column(name = "cliente_nombre", nullable = false, length = 150)
    private String clienteNombre;

    @Column(name = "cliente_telefono", nullable = false, length = 30)
    private String clienteTelefono;

    @Column(name = "cliente_email", nullable = false, length = 150)
    private String clienteEmail;

    @Column(length = 500)
    private String notas;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private EstadoApartadoPlan estado = EstadoApartadoPlan.PENDIENTE;

    /** Como paga el anticipo; null = TARJETA (apartados de antes). */
    @Enumerated(EnumType.STRING)
    @Column(name = "metodo_anticipo", length = 20)
    private MetodoPago metodoAnticipo;

    @Column(name = "comprobante_url", length = 300)
    private String comprobanteUrl;

    /** TRANSFERENCIA: quien reviso que el deposito llego, y cuando. Hasta entonces no hay ingreso ni se da de alta. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "anticipo_validado_por")
    private Usuario anticipoValidadoPor;

    @Column(name = "anticipo_validado_en")
    private LocalDateTime anticipoValidadoEn;

    /** TRANSFERENCIA: al dar de alta, el cliente mostro su comprobante (lo marca convertidoPor). */
    @Column(name = "comprobante_mostrado")
    private Boolean comprobanteMostrado;

    public MetodoPago metodoAnticipoEfectivo() {
        return metodoAnticipo != null ? metodoAnticipo : MetodoPago.TARJETA;
    }

    /** Con tarjeta ya quedo cobrado al apartar; por transferencia, hasta que se valida. */
    public boolean anticipoCobrado() {
        return metodoAnticipoEfectivo() != MetodoPago.TRANSFERENCIA || anticipoValidadoEn != null;
    }

    /** Id del MovimientoFinanciero (anticipo) creado en Caja al solicitarse. */
    @Column(name = "movimiento_financiero_id")
    private Long movimientoFinancieroId;

    @Column(name = "solicitado_en", nullable = false, updatable = false)
    private LocalDateTime solicitadoEn = LocalDateTime.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "convertido_por")
    private Usuario convertidoPor;

    @Column(name = "convertido_en")
    private LocalDateTime convertidoEn;

    /** Alumno (existente o creado en ese momento) al que se le dio de alta la membresia al
     * convertir el apartado -- null mientras siga PENDIENTE o si se cancelo. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alumno_id")
    private Alumno alumno;

    /** Membresia real creada al convertir (el anticipo queda registrado como su primer pago). */
    @Column(name = "membresia_id")
    private Long membresiaId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cancelado_por")
    private Usuario canceladoPor;

    @Column(name = "cancelado_en")
    private LocalDateTime canceladoEn;

    @Column(name = "motivo_cancelacion", length = 500)
    private String motivoCancelacion;

    /** El cliente ya tenia otra membresia vigente o apartada y acepto el aviso de validar en
     *  recepcion que los horarios no se crucen. Null = no aplico. */
    @Column(name = "aviso_cruce_aceptado_en")
    private LocalDateTime avisoCruceAceptadoEn;
}
