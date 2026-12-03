package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

/**
 * POST /api/apartados-plan/{id}/convertir: da de alta la membresia real del apartado y la
 * liga a un alumno. Exactamente uno de alumnoId (alumno que ya existe) o nuevoAlumno (se
 * crea en ese momento con los datos que dejo el cliente, editables por el staff).
 * El anticipo ya cobrado se registra solo como primer pago (no se vuelve a cobrar);
 * montoPagoAdicional es lo que el cliente paga ademas en mostrador (opcional).
 */
public record ConvertirApartadoPlanRequest(
        Long alumnoId,
        @Valid NuevoAlumno nuevoAlumno,
        Set<Long> disciplinaIds,
        LocalDate fechaInicio,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal descuento,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal montoPagoAdicional,
        String metodoPago,
        Long sucursalPreferidaId,
        /** Recepcion le advirtio al alumno lo de los horarios; obligatorio si ya tiene otra membresia vigente. */
        Boolean aceptaAvisoCruce,
        /** TRANSFERENCIA: el cliente mostro su comprobante (obligatorio para dar de alta). */
        Boolean comprobanteMostrado,
        /** metodoPago CREDITO: ver CobroCreditoDto; en efectivo, montoPagoAdicional = lo que entrega. */
        @Size(max = 80) String creditoQr,
        Boolean creditoIdentificacionValidada,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal creditoAbono,
        String creditoMetodoAbono
) {
    public CobroCreditoDto credito() {
        return new CobroCreditoDto(creditoQr, creditoIdentificacionValidada, creditoAbono, creditoMetodoAbono, montoPagoAdicional);
    }

    public record NuevoAlumno(
            @NotBlank @Size(max = 150) String nombre,
            @Size(max = 30) String telefono,
            @Email @Size(max = 150) String email,
            LocalDate fechaNacimiento,
            Long sucursalId,
            Boolean menorDeEdad,
            @Size(max = 150) String tutorNombre,
            Boolean telefonoCompartido
    ) {}
}
