package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "compras")
@Getter
@Setter
public class Compra {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proveedor_id", nullable = false)
    private Proveedor proveedor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EstadoCompra estado = EstadoCompra.PLANEADA;

    @Column(name = "fecha_planeada")
    private LocalDate fechaPlaneada;

    @Column(name = "fecha_realizada")
    private LocalDate fechaRealizada;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal total = BigDecimal.ZERO;

    @Column(length = 500)
    private String notas;

    /** Como se pago la compra (para reportes/rentabilidad). EFECTIVO o TRANSFERENCIA (TARJETA opcional). */
    @Enumerated(EnumType.STRING)
    @Column(name = "metodo_pago", length = 20)
    private MetodoPago metodoPago;

    /** Solo cuando metodoPago=EFECTIVO: true = el dinero salio de una caja (afecta su corte);
     * false = dinero propio/externo (no afecta caja, pero si cuenta como gasto en reportes). */
    @Column(name = "efectivo_de_caja")
    private Boolean efectivoDeCaja;

    /** Caja de la que salio el efectivo (solo si efectivoDeCaja=true). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "caja_id")
    private CajaRegistradora caja;

    /** Cuando se recibio el stock (ver CompraService#recibir). */
    @Column(name = "recibida_en")
    private LocalDateTime recibidaEn;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @OneToMany(mappedBy = "compra", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<CompraItem> items = new ArrayList<>();
}
