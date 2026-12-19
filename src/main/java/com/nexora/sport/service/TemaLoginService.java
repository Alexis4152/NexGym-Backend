package com.nexora.sport.service;

import com.nexora.sport.dto.TemaLoginDtos;
import com.nexora.sport.model.ConfigTemaLogin;
import com.nexora.sport.model.NivelJerarquia;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.ConfigTemaLoginRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Fila unica de {@link ConfigTemaLogin}: si el Login muestra el tema de temporada del mes.
 * Leerla es publico (el Login la consulta sin sesion); cambiarla, solo SUPER_ADMIN.
 */
@Service
public class TemaLoginService {

    private final ConfigTemaLoginRepository repository;

    public TemaLoginService(ConfigTemaLoginRepository repository) {
        this.repository = repository;
    }

    /** Sin fila todavia (nadie lo ha cambiado) cuenta como activado. No escribe nada. */
    @Transactional(readOnly = true)
    public TemaLoginDtos.Vista obtener() {
        return new TemaLoginDtos.Vista(repository.findFirstByOrderByIdAsc()
                .map(ConfigTemaLogin::isTemporadaActiva).orElse(true));
    }

    /** Activa o desactiva el tema de temporada en el Login de todos los centros. */
    @Transactional
    public TemaLoginDtos.Vista actualizar(boolean temporadaActiva, Usuario actor) {
        if (actor == null || actor.getRol() == null || actor.getRol().getNivel() != NivelJerarquia.SUPER_ADMIN) {
            throw new AccessDeniedException("Solo un SUPER_ADMIN puede cambiar el tema del inicio de sesión");
        }
        ConfigTemaLogin config = repository.findFirstByOrderByIdAsc().orElseGet(ConfigTemaLogin::new);
        config.setTemporadaActiva(temporadaActiva);
        config.setActualizadoPor(actor);
        config.setUpdatedAt(LocalDateTime.now());
        repository.save(config);
        return new TemaLoginDtos.Vista(temporadaActiva);
    }
}
