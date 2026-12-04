package com.nexora.sport.security;

import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.VentanaMantenimientoService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * Durante una ventana de mantenimiento en curso corta toda peticion de un usuario con sesion
 * que no sea SUPER_ADMIN, incluidas las sesiones que ya estaban abiertas (en su siguiente accion
 * el frontend lo manda a la pantalla de mantenimiento). Responde 503 via MantenimientoActivoException.
 *
 * No aplica a /api/public/** (el Login lee de ahi la ventana; kiosco, tienda en linea, Mis clases
 * y ARCO publico siguen funcionando) ni a login/refresh/logout y recuperacion de contrasena:
 * login y refresh validan por su cuenta en AuthService y logout debe funcionar siempre.
 * El resto de /api/auth/** (me, cambiar contrasena, aceptar terminos) SI se corta.
 */
@Component
public class MantenimientoInterceptor implements HandlerInterceptor {

    private static final Set<String> AUTH_LIBRES = Set.of(
            "/api/auth/login", "/api/auth/refresh", "/api/auth/logout",
            "/api/auth/forgot-password", "/api/auth/reset-password");

    private final VentanaMantenimientoService service;

    public MantenimientoInterceptor(VentanaMantenimientoService service) {
        this.service = service;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String path = request.getRequestURI();
        if (!path.startsWith("/api/") || path.startsWith("/api/public/") || AUTH_LIBRES.contains(path)) {
            return true;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Usuario usuario) {
            service.validarPuedeOperar(usuario);
        }
        return true;
    }
}
