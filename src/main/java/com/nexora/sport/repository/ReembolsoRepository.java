package com.nexora.sport.repository;

import com.nexora.sport.model.EstadoReembolso;
import com.nexora.sport.model.Reembolso;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;

public interface ReembolsoRepository extends JpaRepository<Reembolso, Long> {

    // Mismo alcance por sucursal que FaltanteRepository (la del corte del aporte).
    String ALCANCE = " left join r.corteOrigen c left join c.cajaRegistradora cr left join cr.sucursal cs " +
            "left join c.usuario cu left join cu.sucursal us where r.centro.id = :centroId " +
            "and (:sucursalIds is null or coalesce(cs.id, us.id) in :sucursalIds) ";

    @Query("select r from Reembolso r" + ALCANCE + "and r.estado = :estado order by r.createdAt desc")
    Page<Reembolso> buscar(@Param("centroId") Long centroId, @Param("sucursalIds") Collection<Long> sucursalIds,
                           @Param("estado") EstadoReembolso estado, Pageable pageable);

    @Query("select coalesce(sum(r.monto), 0) from Reembolso r" + ALCANCE
            + "and r.estado = com.nexora.sport.model.EstadoReembolso.PENDIENTE")
    BigDecimal totalPendiente(@Param("centroId") Long centroId, @Param("sucursalIds") Collection<Long> sucursalIds);
}
