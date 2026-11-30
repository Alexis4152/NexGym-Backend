package com.nexora.sport.service;

import com.nexora.sport.repository.ReservaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * Corre una vez al dia: las reservas de dias anteriores que siguen RESERVADA (nadie paso
 * lista con ellas, ver AsistenciaService#registrar) quedan NO_ASISTIO.
 */
@Component
public class ReservaNoAsistioJob {

    private static final Logger log = LoggerFactory.getLogger(ReservaNoAsistioJob.class);

    private final ReservaRepository reservaRepository;

    public ReservaNoAsistioJob(ReservaRepository reservaRepository) {
        this.reservaRepository = reservaRepository;
    }

    @Scheduled(cron = "0 10 0 * * *")
    @Transactional
    public void marcarNoAsistidas() {
        int n = reservaRepository.marcarNoAsistidas(LocalDate.now());
        if (n > 0) log.info("Reservas marcadas como NO_ASISTIO: {}", n);
    }
}
