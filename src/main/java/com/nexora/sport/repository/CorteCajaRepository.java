package com.nexora.sport.repository;

import com.nexora.sport.model.CorteCaja;
import com.nexora.sport.model.EstadoCorteCaja;
import com.nexora.sport.model.Usuario;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CorteCajaRepository extends JpaRepository<CorteCaja, Long> {
    Optional<CorteCaja> findFirstByUsuarioIdAndEstado(Long usuarioId, EstadoCorteCaja estado);
    Optional<CorteCaja> findFirstByUsuarioIdAndEstadoAndCentroId(Long usuarioId, EstadoCorteCaja estado, Long centroId);
    Optional<CorteCaja> findFirstByCajaRegistradoraIdAndEstado(Long cajaId, EstadoCorteCaja estado);
    boolean existsByUsuarioIdAndAbiertoEnBetween(Long usuarioId, LocalDateTime desde, LocalDateTime hasta);
    Page<CorteCaja> findByCentroId(Long centroId, Pageable pageable);
    List<CorteCaja> findByCentroIdAndEstado(Long centroId, EstadoCorteCaja estado);

    /** Filtros homologados con DemoPV#CashCutController (desde/hasta/estado/cajero, todos opcionales),
     * mas dos capas de alcance por sucursal (CorteCaja no tiene columna propia de sucursal: se
     * deriva de la del cajero que lo abrio, c.usuario.sucursal):
     *  - sucursalIds: el alcance AUTORIZADO del actor (Encargado/Admin) -- null = sin restriccion
     *    (Dueno/SUPER_ADMIN); nunca lo manda el cliente, lo calcula CorteCajaService#listar.
     *  - sucursalId: el filtro OPCIONAL que el propio Dueno eligio en pantalla ("ver solo esta
     *    sucursal"), independiente del anterior. */
    // Sucursal del corte = la de su caja; los cortes anteriores a las cajas (sin caja) usan la
    // del cajero. left join: sin caja/sin sucursal no deben desaparecer del listado.
    @Query("select c from CorteCaja c left join c.cajaRegistradora cr left join cr.sucursal cs " +
           "left join c.usuario u left join u.sucursal us where c.centro.id = :centroId " +
           // cast(:x as tipo) en el "is null": ver nota en VentaRepository/ApartadoRepository.
           "and (cast(:desde as timestamp) is null or c.abiertoEn >= :desde) " +
           "and (cast(:hasta as timestamp) is null or c.abiertoEn < :hasta) " +
           "and (cast(:estado as string) is null or c.estado = :estado) " +
           "and (cast(:usuarioId as long) is null or c.usuario.id = :usuarioId) " +
           "and (:sucursalIds is null or coalesce(cs.id, us.id) in :sucursalIds) " +
           "and (cast(:sucursalId as long) is null or coalesce(cs.id, us.id) = :sucursalId) " +
           "order by c.abiertoEn desc")
    Page<CorteCaja> buscar(@Param("centroId") Long centroId, @Param("desde") LocalDateTime desde,
                           @Param("hasta") LocalDateTime hasta, @Param("estado") EstadoCorteCaja estado,
                           @Param("usuarioId") Long usuarioId, @Param("sucursalIds") Collection<Long> sucursalIds,
                           @Param("sucursalId") Long sucursalId, Pageable pageable);

    /** Cajeros distintos que han abierto un corte en este centro, para el filtro (no requiere seccion USUARIOS). */
    @Query("select distinct c.usuario from CorteCaja c where c.centro.id = :centroId order by c.usuario.nombre")
    List<Usuario> cajerosDelCentro(@Param("centroId") Long centroId);

    // ---- fases 2 y 3: entregas, diferencias pendientes y fin de dia (mismo alcance por sucursal que buscar)
    String ALCANCE = " left join c.cajaRegistradora cr left join cr.sucursal cs left join c.usuario u " +
            "left join u.sucursal us where c.centro.id = :centroId " +
            "and (:sucursalIds is null or coalesce(cs.id, us.id) in :sucursalIds) ";

    /** "Ultimas entregas de caja": cortes que recibieron una caja con entrega previa. */
    @Query("select c from CorteCaja c" + ALCANCE + "and c.montoInicialEsperado is not null order by c.abiertoEn desc")
    Page<CorteCaja> entregas(@Param("centroId") Long centroId, @Param("sucursalIds") Collection<Long> sucursalIds,
                             Pageable pageable);

    @Query("select count(c) from CorteCaja c" + ALCANCE + "and c.estadoEntrega = com.nexora.sport.model.EstadoDiferencia.DIFERENCIA")
    long contarEntregasSinResolver(@Param("centroId") Long centroId, @Param("sucursalIds") Collection<Long> sucursalIds);

    @Query("select count(c) from CorteCaja c" + ALCANCE + "and c.estadoArqueo = com.nexora.sport.model.EstadoDiferencia.DIFERENCIA")
    long contarArqueosSinResolver(@Param("centroId") Long centroId, @Param("sucursalIds") Collection<Long> sucursalIds);

    /** Cortes cerrados de una caja desde su ultimo fin de dia (los que van en el reporte). */
    @Query("select c from CorteCaja c where c.cajaRegistradora.id = :cajaId " +
           "and c.estado = com.nexora.sport.model.EstadoCorteCaja.CERRADO and c.cerradoEn > :desde order by c.cerradoEn")
    List<CorteCaja> cerradosDesde(@Param("cajaId") Long cajaId, @Param("desde") LocalDateTime desde);

    /** Cortes cerrados de una caja dentro de una ventana (reporte del cierre automatico: el techo
     * evita que se cuele un corte del dia nuevo cuando el cierre es de madrugada). */
    @Query("select c from CorteCaja c where c.cajaRegistradora.id = :cajaId " +
           "and c.estado = com.nexora.sport.model.EstadoCorteCaja.CERRADO " +
           "and c.cerradoEn > :desde and c.cerradoEn <= :hasta order by c.cerradoEn")
    List<CorteCaja> cerradosEntre(@Param("cajaId") Long cajaId, @Param("desde") LocalDateTime desde,
                                  @Param("hasta") LocalDateTime hasta);

    /** Cortes que van en un reporte de fin de dia, en el orden en que se cerraron. */
    List<CorteCaja> findByReporteFinDiaIdOrderByCerradoEnAsc(Long reporteFinDiaId);

    /** Cortes cerrados de una caja en un rango que todavia no estan ligados a un reporte (cortes
     * de antes de que se guardaran los reportes; ver ReporteFinDiaService#cortesAnteriores). */
    @Query("select c from CorteCaja c where c.cajaRegistradora.id = :cajaId and c.reporteFinDia is null " +
           "and c.estado = com.nexora.sport.model.EstadoCorteCaja.CERRADO " +
           "and c.cerradoEn >= :desde and c.cerradoEn < :hasta order by c.cerradoEn")
    List<CorteCaja> cerradosSinReporteEntre(@Param("cajaId") Long cajaId, @Param("desde") LocalDateTime desde,
                                            @Param("hasta") LocalDateTime hasta);
}
