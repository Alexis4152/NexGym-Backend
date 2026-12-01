package com.nexora.sport.repository;

import com.nexora.sport.model.EventoAcceso;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface EventoAccesoRepository extends JpaRepository<EventoAcceso, Long> {

    /** Eventos de hoy posteriores a `desdeId`, de las sucursales indicadas (null = todas), mas nuevos primero. */
    @Query("select e from EventoAcceso e where e.centro.id = :centroId and e.id > :desdeId and e.fechaHora >= :desde " +
           "and (:todas = true or e.sucursal.id in :sucursales) order by e.id desc")
    List<EventoAcceso> recientes(@Param("centroId") Long centroId, @Param("desdeId") Long desdeId,
                                 @Param("desde") LocalDateTime desde, @Param("todas") boolean todas,
                                 @Param("sucursales") Collection<Long> sucursales,
                                 org.springframework.data.domain.Pageable pageable);
}
