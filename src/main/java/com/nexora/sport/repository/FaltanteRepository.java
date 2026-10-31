package com.nexora.sport.repository;

import com.nexora.sport.model.EstadoFaltante;
import com.nexora.sport.model.Faltante;
import com.nexora.sport.model.OrigenFaltante;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Optional;

public interface FaltanteRepository extends JpaRepository<Faltante, Long> {

    // Sucursal del faltante = la de la caja de su corte (o la del cajero en cortes sin caja);
    // sucursalIds null = sin restriccion (Dueño/SUPER_ADMIN), igual que CorteCajaRepository#buscar.
    String ALCANCE = " left join f.corteOrigen c left join c.cajaRegistradora cr left join cr.sucursal cs " +
            "left join c.usuario cu left join cu.sucursal us where f.centro.id = :centroId " +
            "and (:sucursalIds is null or coalesce(cs.id, us.id) in :sucursalIds) ";

    @Query("select f from Faltante f" + ALCANCE + "and f.estado in :estados order by f.createdAt desc")
    Page<Faltante> buscar(@Param("centroId") Long centroId, @Param("sucursalIds") Collection<Long> sucursalIds,
                          @Param("estados") Collection<EstadoFaltante> estados, Pageable pageable);

    @Query("select coalesce(sum(f.monto - f.abonado), 0) from Faltante f" + ALCANCE
            + "and f.estado <> com.nexora.sport.model.EstadoFaltante.PAGADO")
    BigDecimal totalPendiente(@Param("centroId") Long centroId, @Param("sucursalIds") Collection<Long> sucursalIds);

    Optional<Faltante> findFirstByCorteOrigenIdAndOrigen(Long corteId, OrigenFaltante origen);
}
