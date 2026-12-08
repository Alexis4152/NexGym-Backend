package com.nexora.sport.repository;

import com.nexora.sport.model.MovimientoInventario;
import com.nexora.sport.model.TipoMovimientoInventario;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface MovimientoInventarioRepository extends JpaRepository<MovimientoInventario, Long> {
    Page<MovimientoInventario> findByArticuloIdOrderByCreatedAtDesc(Long articuloId, Pageable pageable);

    /** Bitacora de movimientos del centro con filtros opcionales (pestaña "Movimientos" del inventario),
     * homologada con DemoPV: por sucursal, articulo, tipo de movimiento, usuario y rango de fechas.
     * Scope por centro siempre; la sucursal la acota InventarioService segun el alcance del actor.
     * cast(... as long/timestamp): sin el cast Postgres no infiere el tipo del parametro cuando es null. */
    @Query("select m from MovimientoInventario m " +
           "where m.articulo.centro.id = :centroId " +
           "and (cast(:sucursalId as long) is null or m.articulo.sucursal.id = :sucursalId) " +
           "and (cast(:q as string) is null or lower(m.articulo.nombre) like lower(concat('%', cast(:q as string), '%')) " +
           "     or lower(m.articulo.codigoBarras) like lower(concat('%', cast(:q as string), '%'))) " +
           "and (:tipo is null or m.tipo = :tipo) " +
           "and (cast(:usuarioId as long) is null or m.registradoPor.id = :usuarioId) " +
           "and (cast(:desde as timestamp) is null or m.createdAt >= :desde) " +
           "and (cast(:hasta as timestamp) is null or m.createdAt <= :hasta) " +
           "order by m.createdAt desc")
    Page<MovimientoInventario> buscar(@Param("centroId") Long centroId,
                                       @Param("sucursalId") Long sucursalId,
                                       @Param("q") String q,
                                       @Param("tipo") TipoMovimientoInventario tipo,
                                       @Param("usuarioId") Long usuarioId,
                                       @Param("desde") LocalDateTime desde,
                                       @Param("hasta") LocalDateTime hasta,
                                       Pageable pageable);
}
