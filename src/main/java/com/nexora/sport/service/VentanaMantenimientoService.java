package com.nexora.sport.service;

import com.nexora.sport.dto.VentanaMantenimientoDtos;
import com.nexora.sport.exception.MantenimientoActivoException;
import com.nexora.sport.model.NivelJerarquia;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.model.VentanaMantenimiento;
import com.nexora.sport.repository.VentanaMantenimientoRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Ventanas de mantenimiento de la plataforma (replica el modulo de DemoPV): el SUPER_ADMIN
 * programa inicio/fin, el Login de todos muestra el aviso y, mientras la ventana esta en curso,
 * solo el SUPER_ADMIN puede iniciar sesion y operar (MantenimientoInterceptor + login/refresh).
 */
@Service
public class VentanaMantenimientoService {

    public static final String FASE_PROGRAMADA = "PROGRAMADA";
    public static final String FASE_EN_CURSO = "EN_CURSO";

    // Cache corto de "hay una ventana en curso?": el interceptor lo pregunta en CADA peticion y
    // no se quiere una consulta por request. Se invalida al programar/prolongar/cancelar, asi
    // que un cambio hecho desde el panel aplica de inmediato en esta instancia.
    private static final long CACHE_MS = 15_000;
    private volatile Optional<VentanaMantenimiento> enCursoCache = Optional.empty();
    private volatile long cacheEnMs = 0;

    private final VentanaMantenimientoRepository repository;

    public VentanaMantenimientoService(VentanaMantenimientoRepository repository) {
        this.repository = repository;
    }

    /** Ventana en curso en este momento (empezo y no ha terminado), si la hay. */
    public Optional<VentanaMantenimiento> enCurso() {
        long ahoraMs = System.currentTimeMillis();
        if (ahoraMs - cacheEnMs > CACHE_MS) {
            LocalDateTime ahora = LocalDateTime.now();
            enCursoCache = repository.findFirstByFinAfterOrderByInicioAsc(ahora)
                    .filter(v -> !ahora.isBefore(v.getInicio()));
            cacheEnMs = ahoraMs;
        }
        // Se revalida contra la hora actual: pudo empezar o terminar dentro del cache.
        LocalDateTime ahora = LocalDateTime.now();
        return enCursoCache.filter(v -> !ahora.isBefore(v.getInicio()) && ahora.isBefore(v.getFin()));
    }

    /**
     * Con una ventana en curso solo el SUPER_ADMIN puede entrar y operar (para hacer pruebas);
     * a cualquier otro se le corta con MantenimientoActivoException (503).
     */
    public void validarPuedeOperar(Usuario usuario) {
        if (usuario == null || esSuperAdmin(usuario)) return;
        enCurso().ifPresent(v -> { throw new MantenimientoActivoException(v.getFin()); });
    }

    /** La ventana relevante ahora (en curso o la proxima programada), si hay alguna. */
    @Transactional(readOnly = true)
    public Optional<VentanaMantenimientoDtos.Vista> actual() {
        return repository.findFirstByFinAfterOrderByInicioAsc(LocalDateTime.now()).map(this::toVista);
    }

    /** Solo puede haber una ventana relevante a la vez: para otra, primero cancela o deja terminar la actual. */
    @Transactional
    public VentanaMantenimientoDtos.Vista programar(VentanaMantenimientoDtos.CrearRequest req, Usuario actor) {
        exigirSuperAdmin(actor);
        if (!req.fin().isAfter(req.inicio())) {
            throw new IllegalArgumentException("La hora de fin debe ser posterior a la de inicio");
        }
        if (repository.findFirstByFinAfterOrderByInicioAsc(LocalDateTime.now()).isPresent()) {
            throw new IllegalStateException("Ya hay una ventana de mantenimiento programada o en curso");
        }
        VentanaMantenimiento v = new VentanaMantenimiento();
        v.setInicio(req.inicio());
        v.setFin(req.fin());
        v.setCreadaPor(actor);
        VentanaMantenimiento guardada = repository.save(v);
        invalidarCache();
        return toVista(guardada);
    }

    /** Prolonga una ventana que no ha terminado a una hora de fin posterior a la actual. */
    @Transactional
    public VentanaMantenimientoDtos.Vista extender(Long id, VentanaMantenimientoDtos.ExtenderRequest req, Usuario actor) {
        exigirSuperAdmin(actor);
        VentanaMantenimiento v = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Ventana no encontrada: " + id));
        if (!v.getFin().isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("Esta ventana ya terminó, no se puede prolongar");
        }
        if (!req.fin().isAfter(v.getFin())) {
            throw new IllegalArgumentException("La nueva hora de fin debe ser posterior a la actual");
        }
        v.setFin(req.fin());
        v.setActualizadaPor(actor);
        v.setUpdatedAt(LocalDateTime.now());
        VentanaMantenimiento guardada = repository.save(v);
        invalidarCache();
        return toVista(guardada);
    }

    /**
     * Termina YA una ventana en curso (el trabajo acabo antes de lo previsto): su fin pasa a ser
     * este momento, asi que el Login deja de mostrar el mantenimiento y todos pueden volver a
     * entrar de inmediato. Queda en la base como una ventana terminada, con quien la termino.
     */
    @Transactional
    public VentanaMantenimientoDtos.Vista terminarAhora(Long id, Usuario actor) {
        exigirSuperAdmin(actor);
        VentanaMantenimiento v = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Ventana no encontrada: " + id));
        LocalDateTime ahora = LocalDateTime.now();
        if (v.getInicio().isAfter(ahora)) {
            throw new IllegalArgumentException("Esta ventana todavía no empieza: cancélala en lugar de terminarla");
        }
        if (!v.getFin().isAfter(ahora)) {
            throw new IllegalArgumentException("Esta ventana ya terminó");
        }
        v.setFin(ahora);
        v.setActualizadaPor(actor);
        v.setUpdatedAt(ahora);
        VentanaMantenimiento guardada = repository.save(v);
        invalidarCache();
        return toVista(guardada);
    }

    /**
     * Cancela una ventana que TODAVIA NO EMPIEZA (corregir una programada por error). Una vez
     * en curso ya no se cancela: se prolonga o se termina ya ({@link #terminarAhora}).
     */
    @Transactional
    public void cancelar(Long id, Usuario actor) {
        exigirSuperAdmin(actor);
        VentanaMantenimiento v = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Ventana no encontrada: " + id));
        if (!v.getInicio().isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("Esta ventana ya empezó, no se puede cancelar");
        }
        repository.delete(v);
        invalidarCache();
    }

    private void invalidarCache() {
        cacheEnMs = 0;
    }

    private static boolean esSuperAdmin(Usuario u) {
        return u.getRol() != null && u.getRol().getNivel() == NivelJerarquia.SUPER_ADMIN;
    }

    private void exigirSuperAdmin(Usuario actor) {
        if (actor == null || !esSuperAdmin(actor)) {
            throw new AccessDeniedException("Solo un SUPER_ADMIN puede administrar ventanas de mantenimiento");
        }
    }

    private VentanaMantenimientoDtos.Vista toVista(VentanaMantenimiento v) {
        LocalDateTime ahora = LocalDateTime.now();
        boolean enCurso = !ahora.isBefore(v.getInicio()) && ahora.isBefore(v.getFin());
        return new VentanaMantenimientoDtos.Vista(v.getId(), v.getInicio(), v.getFin(),
                enCurso ? FASE_EN_CURSO : FASE_PROGRAMADA);
    }
}
