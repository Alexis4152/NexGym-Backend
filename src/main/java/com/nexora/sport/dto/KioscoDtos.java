package com.nexora.sport.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

/** DTOs del modo kiosco (dispositivos de acceso) y de los avisos a recepcion. */
public final class KioscoDtos {

    private KioscoDtos() {}

    /**
     * Alta o edicion de un dispositivo. tipoControl: PANTALLA (default) o TORNIQUETE.
     * modoLectura: LECTOR (default) o CAMARA.
     */
    public record DispositivoRequest(
            @NotBlank @Size(max = 80) String nombre,
            @NotNull Long sucursalId,
            String tipoControl,
            String modoLectura,
            /** Enlace propio (p. ej. "plaza"); vacio = se toma del nombre de la sucursal. */
            @Size(max = 60) String enlace
    ) {}

    /**
     * @param codigoVinculacion solo mientras esta pendiente de vincular y vigente: se escribe una
     *                          vez en la pantalla para conectarla.
     */
    public record DispositivoDto(
            Long id,
            String nombre,
            Long sucursalId,
            String sucursalNombre,
            String tipoControl,
            String modoLectura,
            boolean vinculado,
            LocalDateTime vinculadoEn,
            LocalDateTime ultimoUso,
            boolean activo,
            String codigoVinculacion,
            LocalDateTime codigoExpiraEn,
            String enlace
    ) {}

    /** enlace: el de la pagina donde se abrio la pantalla; el codigo tiene que ser de esa pantalla. */
    public record VincularRequest(@NotBlank @Size(max = 20) String codigo, @Size(max = 60) String enlace) {}

    /** Lo publico de una pantalla, para mostrar su marca antes de vincularla (sin nada sensible). */
    public record PantallaDto(String enlace, String dispositivoNombre, String sucursalNombre, String centroNombre,
                              String logoUrl, String colorPrimario) {}

    /** Lo que la pantalla necesita para mostrarse (nombre del centro, logo, sucursal, como lee el QR). */
    public record InfoDto(
            String dispositivoNombre,
            String sucursalNombre,
            String centroNombre,
            String logoUrl,
            String modoLectura,
            /** Color de marca del centro (#RRGGBB): la pantalla se pinta con el. */
            String colorPrimario,
            String enlace
    ) {}

    /** El token se entrega UNA sola vez, al vincular; la pantalla lo guarda. */
    public record VinculacionDto(String token, InfoDto info) {}

    /**
     * Un escaneo. Si el alumno tenia varias opciones, la pantalla vuelve a mandar el mismo QR
     * con la que eligio (claseId o disciplinaId, y membresiaId).
     */
    public record EscaneoRequest(
            @NotBlank @Size(max = 80) String qr,
            Long claseId,
            Long disciplinaId,
            Long membresiaId
    ) {}

    /** Una opcion para que el alumno elija en la pantalla. */
    public record OpcionDto(
            Long claseId,
            Long disciplinaId,
            Long membresiaId,
            String titulo,
            String detalle,
            String membresia
    ) {}

    /**
     * Lo que muestra la pantalla.
     *
     * @param tipo        ENTRADA, ENTRADA_FUERA_HORARIO, YA_REGISTRADO, RECHAZADO o ELEGIR.
     * @param nivel       color/semantica para el alumno: EXITO (verde), ADVERTENCIA (amarillo),
     *                    ERROR (rojo) o ELEGIR (neutro). Lo usa la pantalla para pintarse; es
     *                    independiente de {@code tipo} (un RECHAZADO puede ser aviso o error).
     * @param titulo      texto grande ("¡Hola, Ana!", "Clase llena").
     * @param mensaje     segunda linea ("Te damos la bienvenida a Box · 7:00").
     * @param indicacion  instruccion extra, p. ej. "Pasa a recepción para…" (puede ser null).
     * @param abrir       si un torniquete deberia abrir (para cuando se integre uno).
     */
    public record ResultadoDto(
            String tipo,
            String nivel,
            String titulo,
            String mensaje,
            String indicacion,
            String fotoUrl,
            List<OpcionDto> opciones,
            boolean abrir
    ) {}

    /** Aviso para recepcion. */
    public record EventoDto(
            Long id,
            LocalDateTime fechaHora,
            String resultado,
            Long alumnoId,
            String alumnoNombre,
            String fotoUrl,
            String dispositivoNombre,
            String sucursalNombre,
            String mensajeAlumno,
            String detallePersonal,
            boolean requiereAtencion,
            boolean atendido,
            String atendidoPorNombre
    ) {}
}
