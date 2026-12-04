package com.nexora.sport.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexora.sport.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Lo que responde la API cuando una peticion llega a un endpoint protegido SIN sesion valida
 * (sin token, token corrupto o vencido: JwtAuthFilter no lleno el SecurityContext). Igual que
 * en DemoPV.
 *
 * Sin este bean Spring responde 403 tanto para "no autenticado" como para "sin permiso", y el
 * frontend no puede distinguirlos: el interceptor de axios solo renueva la sesion con 401, asi
 * que con el access token vencido (30 min) nunca se refrescaba. Con este bean "no autenticado"
 * siempre es 401; un 403 real (autenticado pero sin permiso) sigue siendo 403.
 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper objectMapper;

    public RestAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        // Antes de getWriter(): sin esto Tomcat escribe en ISO-8859-1 y las tildes salen corruptas.
        response.setCharacterEncoding("UTF-8");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(
                objectMapper.writeValueAsString(ApiResponse.error("Sesión expirada, vuelve a iniciar sesión")));
    }
}
