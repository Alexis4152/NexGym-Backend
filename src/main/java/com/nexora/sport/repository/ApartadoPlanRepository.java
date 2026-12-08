package com.nexora.sport.repository;

import com.nexora.sport.model.ApartadoPlan;
import com.nexora.sport.model.EstadoApartadoPlan;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface ApartadoPlanRepository extends JpaRepository<ApartadoPlan, Long> {

    long countByCentroIdAndEstado(Long centroId, EstadoApartadoPlan estado);

    /** Mismo patron de filtros opcionales que ApartadoRepository#buscar (ver ahi el porque
     * del cast(:x as tipo) en cada "is null"). */
    @Query("select a from ApartadoPlan a where a.centro.id = :centroId " +
           "and (cast(:estado as string) is null or a.estado = :estado) " +
           "and (cast(:desde as timestamp) is null or a.solicitadoEn >= :desde) " +
           "and (cast(:hasta as timestamp) is null or a.solicitadoEn < :hasta) " +
           "and (cast(:q as string) is null or lower(a.clienteNombre) like lower(concat('%', cast(:q as string), '%')) " +
           "     or a.clienteTelefono like concat('%', cast(:q as string), '%') " +
           "     or lower(a.planNombreSnapshot) like lower(concat('%', cast(:q as string), '%'))) " +
           "order by a.solicitadoEn desc")
    Page<ApartadoPlan> buscar(@Param("centroId") Long centroId, @Param("estado") EstadoApartadoPlan estado,
                               @Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta,
                               @Param("q") String q, Pageable pageable);

    /** Anticipos de apartado de plan pagados por TRANSFERENCIA en un rango (para el reporte de fin
     * de dia, como bloque informativo: no entran al corte). Incluye validados y pendientes. */
    @Query("select a from ApartadoPlan a where a.centro.id = :centroId " +
           "and a.metodoAnticipo = com.nexora.sport.model.MetodoPago.TRANSFERENCIA " +
           "and a.solicitadoEn >= :desde and a.solicitadoEn < :hasta " +
           "order by a.solicitadoEn asc")
    java.util.List<ApartadoPlan> anticiposTransferenciaEntre(@Param("centroId") Long centroId,
                                                             @Param("desde") LocalDateTime desde,
                                                             @Param("hasta") LocalDateTime hasta);

    /** Para ARCO (resumen de Acceso): apartados de plan por correo o telefono del cliente. Vacio = no filtra por ese dato. */
    @Query("select a from ApartadoPlan a where (:email <> '' and lower(a.clienteEmail) = lower(:email)) " +
           "or (:telefono <> '' and a.clienteTelefono = :telefono) order by a.solicitadoEn desc")
    java.util.List<ApartadoPlan> buscarTitularArco(@Param("email") String email, @Param("telefono") String telefono);

    /** Apartados de plan todavia sin dar de alta de la misma persona en un centro (telefono vacio = solo por correo). */
    @Query("select a from ApartadoPlan a where a.centro.id = :centroId " +
           "and a.estado = com.nexora.sport.model.EstadoApartadoPlan.PENDIENTE " +
           "and ((:email <> '' and lower(a.clienteEmail) = lower(:email)) or (:telefono <> '' and a.clienteTelefono = :telefono))")
    java.util.List<ApartadoPlan> pendientesPorContacto(@Param("centroId") Long centroId, @Param("email") String email,
                                                       @Param("telefono") String telefono);
}
