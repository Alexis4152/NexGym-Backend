package com.nexora.sport.repository;

import com.nexora.sport.model.EstadoVenta;
import com.nexora.sport.model.MetodoPago;
import com.nexora.sport.model.Venta;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface VentaRepository extends JpaRepository<Venta, Long> {

    /** Cobros con tarjeta/transferencia de OTROS turnos que el cajero cancelo durante su turno (informativo en su corte). */
    @Query("select v from Venta v where v.estado = com.nexora.sport.model.EstadoVenta.CANCELADA and v.canceladaPor.id = :usuarioId " +
           "and v.canceladaEn >= :desde and v.canceladaEn <= :hasta and v.corteCaja.id <> :corteId " +
           "and v.metodoPago <> com.nexora.sport.model.MetodoPago.EFECTIVO order by v.canceladaEn")
    List<Venta> canceladasNoEfectivoEnTurno(@Param("usuarioId") Long usuarioId, @Param("corteId") Long corteId,
                                            @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);
    List<Venta> findByCorteCajaId(Long corteCajaId);
    Page<Venta> findByCentroIdOrderByCreatedAtDesc(Long centroId, Pageable pageable);

    /** Filtros homologados con DemoPV#Sales (Desde/Hasta/Cliente/Metodo/Estado, todos opcionales),
     * mas dos capas de alcance por sucursal (v.sucursal: un snapshot tomado al momento de la
     * venta, ver Venta#sucursal -- NO se deriva en vivo de v.usuario.sucursal porque esa
     * referencia es mutable y "movería" ventas viejas si el cajero cambia de sucursal despues):
     *  - sucursalIds: el alcance AUTORIZADO del actor (Encargado/Admin) -- null = sin restriccion
     *    (Dueno/SUPER_ADMIN); nunca lo manda el cliente, lo calcula VentaService#listar.
     *  - sucursalId: el filtro OPCIONAL que el propio Dueno eligio en pantalla ("ver solo esta
     *    sucursal"), independiente del anterior.
     *  - usuarioId: filtro de vendedor (quien registro la venta), opcional. */
    @Query("select v from Venta v where v.centro.id = :centroId " +
           // cast(:x as tipo) en el "is null": sin el cast, esa ocurrencia del parametro
           // (la que va suelta en el "is null", sin comparar contra ninguna columna) no
           // tiene forma de que Postgres infiera su tipo y truena "no se pudo determinar
           // el tipo del parametro $n" (mismo bug de fondo que el de lower(bytea), pero
           // aqui aplica a cualquier tipo no-string: fechas, enums, Long -- ver reporte).
           "and (cast(:desde as timestamp) is null or v.createdAt >= :desde) " +
           "and (cast(:hasta as timestamp) is null or v.createdAt < :hasta) " +
           "and (cast(:cliente as string) is null or lower(v.clienteNombre) like lower(concat('%', cast(:cliente as string), '%'))) " +
           "and (cast(:metodoPago as string) is null or v.metodoPago = :metodoPago) " +
           "and (cast(:estado as string) is null or v.estado = :estado) " +
           "and (cast(:usuarioId as long) is null or v.usuario.id = :usuarioId) " +
           "and (:sucursalIds is null or v.sucursal.id in :sucursalIds) " +
           "and (cast(:sucursalId as long) is null or v.sucursal.id = :sucursalId) " +
           "order by v.createdAt desc")
    Page<Venta> buscar(@Param("centroId") Long centroId, @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta,
                        @Param("cliente") String cliente, @Param("metodoPago") MetodoPago metodoPago,
                        @Param("estado") EstadoVenta estado, @Param("usuarioId") Long usuarioId,
                        @Param("sucursalIds") Collection<Long> sucursalIds, @Param("sucursalId") Long sucursalId, Pageable pageable);

    /** Solo ventas COMPLETADA: una cancelada no debe sumar en ningun reporte. */
    @Query("select coalesce(sum(v.total), 0) from Venta v where v.centro.id = :centroId " +
           "and v.estado = com.nexora.sport.model.EstadoVenta.COMPLETADA and v.createdAt >= :desde and v.createdAt < :hasta")
    BigDecimal sumTotalCompletadas(@Param("centroId") Long centroId, @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    @Query("select count(v) from Venta v where v.centro.id = :centroId " +
           "and v.estado = com.nexora.sport.model.EstadoVenta.COMPLETADA and v.createdAt >= :desde and v.createdAt < :hasta")
    long countCompletadas(@Param("centroId") Long centroId, @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    // CAST(...) en vez de "::date": Spring Data JPA confunde "::" con un named parameter ":xxx" en native queries.
    @Query(nativeQuery = true, value =
            "select CAST(date_trunc('day', v.created_at) as date) as fecha, coalesce(sum(v.total),0) as total, count(*) as cantidad " +
            "from ventas v where v.centro_id = :centroId and v.estado = 'COMPLETADA' " +
            "and v.created_at >= :desde and v.created_at < :hasta group by 1 order by 1")
    List<Object[]> ventasPorDia(@Param("centroId") Long centroId, @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    @Query(nativeQuery = true, value =
            "select CAST(date_trunc('month', v.created_at) as date) as mes, coalesce(sum(v.total),0) as total, count(*) as cantidad " +
            "from ventas v where v.centro_id = :centroId and v.estado = 'COMPLETADA' " +
            "and v.created_at >= :desde and v.created_at < :hasta group by 1 order by 1")
    List<Object[]> ventasPorMes(@Param("centroId") Long centroId, @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    @Query(nativeQuery = true, value =
            "select v.metodo_pago as etiqueta, count(*) as cantidad, coalesce(sum(v.total),0) as total " +
            "from ventas v where v.centro_id = :centroId and v.estado = 'COMPLETADA' " +
            "and v.created_at >= :desde and v.created_at < :hasta group by 1 order by 3 desc")
    List<Object[]> ventasPorMetodoPago(@Param("centroId") Long centroId, @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    @Query(nativeQuery = true, value =
            "select u.id, u.nombre, count(*) as num_ventas, coalesce(sum(v.total),0) as total " +
            "from ventas v join usuarios u on u.id = v.usuario_id " +
            "where v.centro_id = :centroId and v.estado = 'COMPLETADA' and v.created_at >= :desde and v.created_at < :hasta " +
            "group by u.id, u.nombre order by total desc")
    List<Object[]> operacionesPorUsuario(@Param("centroId") Long centroId, @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    /** Para ARCO (resumen de Acceso): ventas con el correo del cliente. */
    @Query("select v from Venta v where lower(v.clienteEmail) = lower(:email) order by v.createdAt desc")
    List<Venta> buscarPorClienteEmailArco(@Param("email") String email);
}
