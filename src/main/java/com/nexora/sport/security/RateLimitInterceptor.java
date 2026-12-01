package com.nexora.sport.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexora.sport.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.time.Duration;
import java.util.Map;

/**
 * Límite de peticiones por IP en los endpoints públicos sin sesión: fuerza bruta en login,
 * spam de correos (recuperar contraseña, avisos de apartado) y probar folios/teléfonos al
 * azar en la consulta de apartados. Igual que el RateLimitInterceptor de DemoPV.
 * <p>
 * La regla se busca por el PATRÓN de la ruta (una sola regla cubre todos los centros), pero
 * la clave usa la URI concreta: el abuso contra la tienda de un centro no gasta el cupo de
 * otro. La IP ya viene resuelta del X-Forwarded-For (server.forward-headers-strategy).
 * El formulario ARCO tiene sus propios límites en PublicArcoController.
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final String TIENDA = "/api/public/centros/{slug}";
    private static final String MIS_CLASES = "/api/public/mis-clases/{token}";

    private static final Map<String, LimiteSolicitudes> REGLAS = Map.ofEntries(
            Map.entry("POST:/api/auth/login", new LimiteSolicitudes(10, Duration.ofMinutes(1))),
            Map.entry("POST:/api/auth/forgot-password", new LimiteSolicitudes(3, Duration.ofMinutes(15))),
            Map.entry("POST:/api/auth/reset-password", new LimiteSolicitudes(10, Duration.ofMinutes(15))),
            // Cada apartado manda correo al personal del centro: límite bajo.
            Map.entry("POST:" + TIENDA + "/apartados", new LimiteSolicitudes(5, Duration.ofMinutes(1))),
            Map.entry("POST:" + TIENDA + "/apartados-plan", new LimiteSolicitudes(5, Duration.ofMinutes(1))),
            // Consultan/cancelan con folio + teléfono: acotado para que no se prueben al azar.
            Map.entry("POST:" + TIENDA + "/apartados/consulta", new LimiteSolicitudes(30, Duration.ofMinutes(15))),
            Map.entry("POST:" + TIENDA + "/apartados/consulta-telefono", new LimiteSolicitudes(30, Duration.ofMinutes(15))),
            Map.entry("POST:" + TIENDA + "/apartados/cancelar", new LimiteSolicitudes(15, Duration.ofMinutes(15))),
            // Enlace "Mis clases" del alumno (el token es la credencial): cambios acotados.
            Map.entry("POST:" + MIS_CLASES + "/avisos", new LimiteSolicitudes(20, Duration.ofMinutes(15))),
            Map.entry("DELETE:" + MIS_CLASES + "/avisos/{avisoId}", new LimiteSolicitudes(20, Duration.ofMinutes(15))),
            Map.entry("POST:" + MIS_CLASES + "/reservas/{reservaId}/cancelar", new LimiteSolicitudes(20, Duration.ofMinutes(15))),
            // Kiosco: el codigo de vinculacion es corto, que no se pueda probar al azar.
            Map.entry("POST:/api/public/kiosco/vincular", new LimiteSolicitudes(10, Duration.ofMinutes(15))),
            // Una entrada con fila: holgado, pero acota a quien use el token para consultar QR al azar.
            Map.entry("POST:/api/public/kiosco/escaneo", new LimiteSolicitudes(120, Duration.ofMinutes(1)))
    );

    private final ObjectMapper objectMapper;

    public RateLimitInterceptor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String patron = (String) request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        LimiteSolicitudes limite = REGLAS.get(request.getMethod() + ":" + (patron != null ? patron : request.getRequestURI()));
        if (limite == null) return true;
        try {
            limite.registrar(request.getRequestURI() + "|" + request.getRemoteAddr());
            return true;
        } catch (IllegalStateException e) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write(objectMapper.writeValueAsString(ApiResponse.error(e.getMessage())));
            return false;
        }
    }
}
