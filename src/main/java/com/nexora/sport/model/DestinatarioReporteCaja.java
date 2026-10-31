package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * Destinatario adicional del reporte de fin de dia de las cajas de un centro: un usuario del
 * sistema o un correo libre (alguien sin acceso). El dueño del centro lo recibe por default
 * sin configurar nada (Centro#reporteCajaAlDueno); estos se suman. Homologado con
 * DemoPV#CashReportRecipient.
 */
@Entity
@Table(name = "destinatarios_reporte_caja")
@Getter
@Setter
public class DestinatarioReporteCaja {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    /** Usuario del sistema; null si es un correo libre. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "usuario_id")
    private Usuario usuario;

    /** Correo libre; null si es un usuario del sistema. */
    @Column(length = 150)
    private String email;
}
