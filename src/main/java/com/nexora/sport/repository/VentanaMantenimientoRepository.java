package com.nexora.sport.repository;

import com.nexora.sport.model.VentanaMantenimiento;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Optional;

public interface VentanaMantenimientoRepository extends JpaRepository<VentanaMantenimiento, Long> {

    /**
     * La ventana relevante ahora mismo: de las que todavia no terminan, la que empieza primero
     * (la que esta en curso o, si no hay, la proxima programada).
     */
    Optional<VentanaMantenimiento> findFirstByFinAfterOrderByInicioAsc(LocalDateTime ahora);
}
