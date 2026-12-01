package com.nexora.sport.config;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Hallazgo C2: en produccion la app no arranca si algun secreto se quedo con el valor de
 * desarrollo que esta en application.properties (y por lo tanto en el repositorio). Con el
 * secreto JWT por defecto cualquiera podria firmar tokens como cualquier usuario.
 *
 * Produccion = APP_ENV=prod (el Dockerfile lo pone por defecto). En local no cambia nada.
 */
@Component
public class SecretosProduccion {

    static final String JWT_DEV = "dev-only-secret-change-in-production-please-0123456789";
    static final String ENCRYPTION_DEV = "solo-para-desarrollo-local-nunca-usar-en-produccion";
    static final String DB_PASSWORD_DEV = "root123";
    static final String ADMIN_PASSWORD_DEV = "CambiaEsta123";
    static final int JWT_MIN_BYTES = 32;

    private final String entorno;
    private final String jwtSecret;
    private final String encryptionKey;
    private final String dbPassword;
    private final String adminPassword;
    private final boolean cookieSecure;

    public SecretosProduccion(@Value("${app.env:dev}") String entorno,
                              @Value("${app.jwt.secret}") String jwtSecret,
                              @Value("${app.encryption.key}") String encryptionKey,
                              @Value("${spring.datasource.password:}") String dbPassword,
                              @Value("${app.seed.super-admin-password:}") String adminPassword,
                              @Value("${app.jwt.refresh-cookie-secure:false}") boolean cookieSecure) {
        this.entorno = entorno;
        this.jwtSecret = jwtSecret;
        this.encryptionKey = encryptionKey;
        this.dbPassword = dbPassword;
        this.adminPassword = adminPassword;
        this.cookieSecure = cookieSecure;
    }

    @PostConstruct
    void validar() {
        if (!"prod".equalsIgnoreCase(entorno)) return;
        List<String> problemas = problemas();
        if (!problemas.isEmpty()) {
            throw new IllegalStateException("Configuracion insegura para produccion (APP_ENV=prod): "
                    + String.join("; ", problemas));
        }
    }

    List<String> problemas() {
        List<String> p = new ArrayList<>();
        if (jwtSecret == null || jwtSecret.equals(JWT_DEV)
                || jwtSecret.getBytes(StandardCharsets.UTF_8).length < JWT_MIN_BYTES) {
            p.add("APP_JWT_SECRET falta, es el de desarrollo o tiene menos de " + JWT_MIN_BYTES + " caracteres");
        }
        if (encryptionKey == null || encryptionKey.isBlank() || encryptionKey.equals(ENCRYPTION_DEV)) {
            p.add("APP_ENCRYPTION_KEY falta o es la de desarrollo");
        }
        if (dbPassword == null || dbPassword.isBlank() || dbPassword.equals(DB_PASSWORD_DEV)) {
            p.add("DB_PASSWORD falta o es la de desarrollo");
        }
        if (ADMIN_PASSWORD_DEV.equals(adminPassword)) {
            p.add("APP_SEED_ADMIN_PASSWORD es la de desarrollo");
        }
        if (!cookieSecure) {
            p.add("APP_COOKIE_SECURE debe ser true (la cookie de sesion solo debe viajar por HTTPS)");
        }
        return p;
    }
}
