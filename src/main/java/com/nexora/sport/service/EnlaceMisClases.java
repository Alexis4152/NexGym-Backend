package com.nexora.sport.service;

import com.nexora.sport.model.Alumno;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** URL del enlace personal "Mis clases" de un alumno (ver Alumno#tokenMisClases). */
@Component
public class EnlaceMisClases {

    @Value("${app.frontend.url}")
    private String frontendUrl;

    /** null si el alumno todavia no tiene token. */
    public String de(Alumno alumno) {
        return alumno.getTokenMisClases() != null ? frontendUrl + "/mis-clases/" + alumno.getTokenMisClases() : null;
    }
}
