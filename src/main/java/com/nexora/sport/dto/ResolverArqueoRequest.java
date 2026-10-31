package com.nexora.sport.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Resolver la diferencia del arqueo de cierre. FALTANTE pide responsableId. */
public record ResolverArqueoRequest(
        @NotBlank(message = "Indica qué pasó") String resolucion,
        @NotBlank(message = "La nota es obligatoria") @Size(max = 200, message = "La nota no puede tener más de 200 caracteres") String nota,
        Long responsableId
) {}
