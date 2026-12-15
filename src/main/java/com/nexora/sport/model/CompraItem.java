package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "compra_items")
@Getter
@Setter
public class CompraItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "compra_id", nullable = false)
    private Compra compra;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "articulo_id")
    private ArticuloInventario articulo;

    /** Sucursal a la que entra la cantidad de esta linea (una compra puede repartir entre varias).
     * Nullable por compatibilidad con compras anteriores al reparto por sucursal. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sucursal_id")
    private Sucursal sucursal;

    @Column(nullable = false, length = 200)
    private String descripcion;

    @Column(nullable = false)
    private int cantidad;

    /** Cantidad de esta linea que ya fue ingresada al inventario por el encargado (ver
     * CompraService#ingresar). El stock solo sube con estos ingresos, no al recibir la compra.
     * Pendiente por ingresar = cantidad - cantidadIngresada. */
    @Column(name = "cantidad_ingresada", columnDefinition = "integer not null default 0")
    private int cantidadIngresada;

    @Column(name = "costo_unitario", nullable = false, precision = 10, scale = 2)
    private BigDecimal costoUnitario;
}
