package com.nexora.sport.repository;

import com.nexora.sport.model.CompraItem;
import com.nexora.sport.model.EstadoCompra;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface CompraItemRepository extends JpaRepository<CompraItem, Long> {

    /**
     * Lineas pendientes de ingresar al inventario: de compras REALIZADA del centro, con cantidad
     * aun por ingresar, opcionalmente acotadas a una sucursal (null = todas las del centro).
     */
    @Query("""
            select i from CompraItem i
            where i.compra.centro.id = :centroId
              and i.compra.estado = :estado
              and i.cantidadIngresada < i.cantidad
              and (:sucursalId is null or i.sucursal.id = :sucursalId)
            order by i.compra.id, i.id
            """)
    List<CompraItem> faltantesPorIngresar(@Param("centroId") Long centroId,
                                          @Param("estado") EstadoCompra estado,
                                          @Param("sucursalId") Long sucursalId);
}
