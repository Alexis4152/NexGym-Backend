package com.nexora.sport.repository;

import com.nexora.sport.model.MovimientoCredito;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface MovimientoCreditoRepository extends JpaRepository<MovimientoCredito, Long> {

    /** Saldo de un alumno: cargos - abonos vigentes. */
    @Query("select coalesce(sum(case when m.tipo = com.nexora.sport.model.TipoMovimientoCredito.CARGO then m.monto else -m.monto end), 0) " +
           "from MovimientoCredito m where m.alumno.id = :alumnoId and m.cancelado = false")
    BigDecimal saldo(@Param("alumnoId") Long alumnoId);

    List<MovimientoCredito> findByAlumnoIdOrderByCreatedAtDescIdDesc(Long alumnoId);

    List<MovimientoCredito> findByVentaIdAndCanceladoFalse(Long ventaId);

    /** [alumnoId, nombre, fotoUrl, saldo, ultimo movimiento] de las cuentas del centro con saldo distinto de cero. */
    @Query("select m.alumno.id, m.alumno.nombre, m.alumno.fotoUrl, " +
           "sum(case when m.tipo = com.nexora.sport.model.TipoMovimientoCredito.CARGO then m.monto else -m.monto end), max(m.createdAt) " +
           "from MovimientoCredito m where m.centro.id = :centroId and m.cancelado = false " +
           "and lower(m.alumno.nombre) like lower(concat('%', :q, '%')) " +
           "group by m.alumno.id, m.alumno.nombre, m.alumno.fotoUrl " +
           "having sum(case when m.tipo = com.nexora.sport.model.TipoMovimientoCredito.CARGO then m.monto else -m.monto end) <> 0 " +
           "order by sum(case when m.tipo = com.nexora.sport.model.TipoMovimientoCredito.CARGO then m.monto else -m.monto end) desc")
    List<Object[]> cuentasConSaldo(@Param("centroId") Long centroId, @Param("q") String q);

    /** [metodoPago, suma] de los abonos vigentes cobrados en un corte (arqueo). */
    @Query("select m.metodoPago, coalesce(sum(m.monto), 0) from MovimientoCredito m " +
           "where m.corteCaja.id = :corteId and m.tipo = com.nexora.sport.model.TipoMovimientoCredito.ABONO and m.cancelado = false " +
           "group by m.metodoPago")
    List<Object[]> abonosPorCorte(@Param("corteId") Long corteId);
}
