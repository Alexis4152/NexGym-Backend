package com.nexora.sport.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Reglas de tiempo del cierre de caja, en un solo lugar (homologado con DemoPV y RestoPOS,
 * CashCloseSchedule):
 * <ul>
 *   <li><b>Dia de negocio:</b> lo que pasa antes de las 4:00 a. m. cuenta para el dia anterior
 *   (un centro que cierra despues de medianoche sigue en "su" dia).</li>
 *   <li><b>Cierre automatico por centro:</b> cuando le toca ({@link #leToca}) y la ventana para
 *   ponerse al dia si el servidor estaba apagado.</li>
 *   <li><b>Reapertura de una caja</b> que hizo su corte de fin de dia ({@link #reabreEn}).</li>
 * </ul>
 */
public final class HorarioCierreCaja {

    /** Antes de esta hora, lo que pasa cuenta para el dia de negocio anterior. */
    public static final LocalTime CORTE_DIA_NEGOCIO = LocalTime.of(4, 0);

    /**
     * Si el cierre no corrio a su hora (servidor apagado o reiniciandose), corre al volver mientras
     * no pase este tiempo. Despues ya no: cerraria cortes del dia siguiente (p. ej. un deploy a
     * media mañana cerraria los cortes abiertos del turno).
     */
    public static final Duration VENTANA_PONERSE_AL_DIA = Duration.ofHours(2);

    private HorarioCierreCaja() {}

    /** Dia de negocio al que pertenece un momento. */
    public static LocalDate diaNegocio(LocalDateTime t) {
        return t.toLocalTime().isBefore(CORTE_DIA_NEGOCIO) ? t.toLocalDate().minusDays(1) : t.toLocalDate();
    }

    /** Inicio (00:00) del dia de negocio al que pertenece un momento. */
    public static LocalDateTime inicioDiaNegocio(LocalDateTime t) {
        return diaNegocio(t).atStartOfDay();
    }

    /** La ocurrencia mas reciente de {@code hora} hasta {@code ahora} (hoy o ayer). */
    public static LocalDateTime ultimaOcurrencia(LocalTime hora, LocalDateTime ahora) {
        LocalDateTime hoy = ahora.toLocalDate().atTime(hora);
        return hoy.isAfter(ahora) ? hoy.minusDays(1) : hoy;
    }

    /**
     * {@code true} si al centro le toca correr el cierre: ya llego su hora, no ha corrido desde
     * entonces y no se paso la ventana para ponerse al dia.
     *
     * @param hora         hora de cierre automatico del centro (null = no tiene)
     * @param ultimaCorrida ultima vez que corrio (null = nunca)
     */
    public static boolean leToca(LocalTime hora, LocalDateTime ultimaCorrida, LocalDateTime ahora) {
        if (hora == null) return false;
        LocalDateTime toca = ultimaOcurrencia(hora, ahora);
        if (ultimaCorrida != null && !ultimaCorrida.isBefore(toca)) return false;
        return !ahora.isAfter(toca.plus(VENTANA_PONERSE_AL_DIA));
    }

    /**
     * Cuando se reabre sola una caja que hizo su corte de fin de dia en {@code cerradaEn}: a la
     * medianoche siguiente, o a las 4:00 a. m. si lo hizo de madrugada (sigue siendo el dia de
     * negocio anterior, asi que no queda bloqueada todo el dia). El cierre automatico del centro
     * la reabre antes si corre primero.
     */
    public static LocalDateTime reabreEn(LocalDateTime cerradaEn) {
        return cerradaEn.toLocalTime().isBefore(CORTE_DIA_NEGOCIO)
                ? cerradaEn.toLocalDate().atTime(CORTE_DIA_NEGOCIO)
                : cerradaEn.toLocalDate().plusDays(1).atStartOfDay();
    }
}
