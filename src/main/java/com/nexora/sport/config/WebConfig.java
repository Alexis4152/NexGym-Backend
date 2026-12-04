package com.nexora.sport.config;

import com.nexora.sport.security.MantenimientoInterceptor;
import com.nexora.sport.security.RateLimitInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;

/** Sirve los archivos subidos (imagenes de articulos, etc.) desde app.uploads.dir en /uploads/**,
 *  registra el limite de peticiones por IP de los endpoints publicos y el corte por ventana
 *  de mantenimiento en curso. */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.uploads.dir:uploads}")
    private String uploadsDir;

    private final RateLimitInterceptor rateLimitInterceptor;
    private final MantenimientoInterceptor mantenimientoInterceptor;

    public WebConfig(RateLimitInterceptor rateLimitInterceptor, MantenimientoInterceptor mantenimientoInterceptor) {
        this.rateLimitInterceptor = rateLimitInterceptor;
        this.mantenimientoInterceptor = mantenimientoInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // Cada interceptor decide por peticion si le aplica; lo demas pasa de largo.
        registry.addInterceptor(rateLimitInterceptor);
        registry.addInterceptor(mantenimientoInterceptor);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = "file:" + Paths.get(uploadsDir).toAbsolutePath().normalize() + "/";
        registry.addResourceHandler("/uploads/**").addResourceLocations(location);
    }
}
