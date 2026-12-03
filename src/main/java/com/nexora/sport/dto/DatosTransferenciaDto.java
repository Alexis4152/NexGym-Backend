package com.nexora.sport.dto;

import com.nexora.sport.model.Centro;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Cuenta del centro para recibir el anticipo de un apartado de membresia por transferencia. */
public record DatosTransferenciaDto(
        boolean activa,
        @Size(max = 80) String banco,
        @Size(max = 150) String titular,
        @Pattern(regexp = "^$|\\d{18}", message = "La CLABE debe tener 18 números") String clabe,
        @Pattern(regexp = "^$|\\d{6,30}", message = "La cuenta o tarjeta solo lleva números (de 6 a 30)") String cuenta,
        @Size(max = 300) String instrucciones
) {
    public static DatosTransferenciaDto de(Centro c) {
        return new DatosTransferenciaDto(c.isTransferenciaActiva(), c.getTransferenciaBanco(), c.getTransferenciaTitular(),
                c.getTransferenciaClabe(), c.getTransferenciaCuenta(), c.getTransferenciaInstrucciones());
    }
}
