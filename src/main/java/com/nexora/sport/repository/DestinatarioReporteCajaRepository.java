package com.nexora.sport.repository;

import com.nexora.sport.model.DestinatarioReporteCaja;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface DestinatarioReporteCajaRepository extends JpaRepository<DestinatarioReporteCaja, Long> {

    List<DestinatarioReporteCaja> findByCentroIdOrderByIdAsc(Long centroId);

    @Modifying
    @Query("delete from DestinatarioReporteCaja d where d.centro.id = :centroId")
    void borrarDelCentro(@Param("centroId") Long centroId);
}
