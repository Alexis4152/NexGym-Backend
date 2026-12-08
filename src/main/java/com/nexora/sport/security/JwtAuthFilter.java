package com.nexora.sport.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;
    private final CustomUserDetailsService userDetailsService;

    public JwtAuthFilter(JwtTokenProvider jwtTokenProvider, CustomUserDetailsService userDetailsService) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                     @NonNull HttpServletResponse response,
                                     @NonNull FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            if (jwtTokenProvider.isValid(token)) {
                String email = jwtTokenProvider.getEmailFromToken(token);
                if (SecurityContextHolder.getContext().getAuthentication() == null) {
                    try {
                        UserDetails user = userDetailsService.loadUserByUsername(email);
                        // Token valido, pero la cuenta fue desactivada (o borrada) EN CALIENTE, estando
                        // la sesion abierta: se corta aqui mismo con un 403 y una senal reconocible
                        // (CUENTA_DESACTIVADA) para que el frontend muestre el aviso y mande al login.
                        // Sin esto, un usuario desactivado seguiria operando hasta que expirara su JWT.
                        if (!user.isEnabled()) {
                            SecurityContextHolder.clearContext();
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType("application/json;charset=UTF-8");
                            response.getWriter().write(
                                    "{\"success\":false,\"message\":\"Tu cuenta fue desactivada. Contacta a tu administrador.\","
                                            + "\"data\":{\"code\":\"CUENTA_DESACTIVADA\"}}");
                            return;
                        }
                        var auth = new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities());
                        auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    } catch (UsernameNotFoundException ex) {
                        // Token bien firmado y vigente, pero su usuario ya no existe (borrado, email
                        // cambiado, o BD reseed con un token viejo en el navegador). Se deja la peticion
                        // SIN autenticar: el endpoint protegido responde 401 limpio (el frontend refresca
                        // o cierra sesion) en vez de un 500 con stacktrace por cada peticion.
                        logger.debug("Token valido de un usuario inexistente: " + ex.getMessage());
                    }
                }
            }
        }
        filterChain.doFilter(request, response);
    }
}
