package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** DTOs del modulo de creditos (fiado). */
public final class CreditoDtos {

    private CreditoDtos() {}

    /**
     * Cuenta de un alumno para el POS: lo que debe hoy y cuanto le queda de credito.
     *
     * @param limite     deuda maxima del centro (null = sin limite)
     * @param disponible lo que todavia puede deber (null = sin limite)
     * @param interesVenta % que se suma a lo que se lleve a credito (null = nada)
     * @param bloqueo    por que no se le vende a credito: NO_AUTORIZADO, INACTIVO, LIMITE, PLAZOS_TOPE o PLAZOS_PRODUCTO (null = si se puede)
     * @param plazosActivo si el centro tiene activo el regimen de credito a plazo
     * @param bloqueadoPlazos si el alumno llego al tope de meses y necesita reactivacion del dueño
     * @param productoVencido si tiene algun credito de producto vencido (no pago su viernes)
     */
    public record CuentaDto(Long alumnoId, String nombre, String fotoUrl, String estado, BigDecimal saldo,
                            BigDecimal limite, BigDecimal disponible, boolean autorizado, BigDecimal interesVenta,
                            String bloqueo, String mensajeBloqueo,
                            boolean plazosActivo, boolean bloqueadoPlazos, boolean productoVencido) {}

    /** Alumno encontrado por nombre o telefono: lo necesario para compararlo con su identificacion (sin su deuda). */
    public record AlumnoCreditoDto(Long alumnoId, String nombre, String fotoUrl, String telefono, java.time.LocalDate fechaNacimiento,
                                   boolean menorDeEdad, String tutorNombre, java.time.LocalDate tutorFechaNacimiento) {}

    public record AutorizarRequest(@NotNull Boolean autorizado) {}

    public record MovimientoDto(Long id, String tipo, BigDecimal monto, Long ventaId, Long pagoMembresiaId, String metodoPago,
                                BigDecimal montoRecibido, BigDecimal cambio, Long corteCajaId, String nota,
                                String registradoPorNombre, LocalDateTime createdAt, boolean cancelado,
                                LocalDateTime canceladoEn, String canceladoPorNombre, String motivoCancelacion,
                                java.time.LocalDate venceEl, boolean mora) {}

    /** Detalle de la cuenta: saldo y todos sus movimientos (el mas reciente primero). */
    public record DetalleDto(CuentaDto cuenta, List<MovimientoDto> movimientos) {}

    /** Renglon del listado de deudores. saldo negativo = saldo a favor del alumno. */
    public record DeudorDto(Long alumnoId, String nombre, String fotoUrl, BigDecimal saldo, LocalDateTime ultimoMovimiento) {}

    public record ResumenDto(BigDecimal totalPorCobrar, int cuentas, List<DeudorDto> deudores) {}

    /** Abono a cuenta desde "Creditos". metodoPago: EFECTIVO, TARJETA o TRANSFERENCIA. */
    public record AbonoRequest(
            @NotNull @Positive
            @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2)
            @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal monto,
            @NotBlank String metodoPago,
            @PositiveOrZero
            @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2)
            @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal montoRecibido,
            @Size(max = 300) String nota
    ) {}

    public record CancelarAbonoRequest(@NotBlank(message = "Escribe el motivo") @Size(max = 300) String motivo) {}
}
