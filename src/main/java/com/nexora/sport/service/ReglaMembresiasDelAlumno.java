package com.nexora.sport.service;

import com.nexora.sport.exception.FieldConflictException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.AlumnoRepository;
import com.nexora.sport.repository.ApartadoPlanRepository;
import com.nexora.sport.repository.MembresiaRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Regla de varias membresias por alumno:
 *  - No puede tener dos veces el mismo plan vigente (activo, por iniciar o suspendido) ni
 *    apartarlo otra vez mientras tiene uno apartado sin dar de alta. Para extenderlo esta "Renovar".
 *  - Si contrata o aparta un plan DISTINTO teniendo otro vigente/apartado, se le avisa que valide
 *    en recepcion que los horarios de ambas no se crucen o que considere otra instalacion, y tiene
 *    que aceptarlo (casilla aceptaAvisoCruce). En recepcion, quien da de alta se lo menciona y lo marca.
 * El error del aviso va como error de campo "aceptaAvisoCruce" para que el frontend muestre la casilla.
 */
@Component
public class ReglaMembresiasDelAlumno {

    static final String CAMPO_AVISO = "aceptaAvisoCruce";
    private static final int MAX_ALUMNOS_POR_CONTACTO = 20;

    private final MembresiaRepository membresiaRepository;
    private final ApartadoPlanRepository apartadoPlanRepository;
    private final AlumnoRepository alumnoRepository;

    public ReglaMembresiasDelAlumno(MembresiaRepository membresiaRepository, ApartadoPlanRepository apartadoPlanRepository,
                                    AlumnoRepository alumnoRepository) {
        this.membresiaRepository = membresiaRepository;
        this.apartadoPlanRepository = apartadoPlanRepository;
        this.alumnoRepository = alumnoRepository;
    }

    /**
     * Recepcion (alta manual o al convertir un apartado). Devuelve true si el aviso aplico y se
     * acepto (para guardar la constancia en la membresia).
     */
    public boolean validarAlta(Alumno alumno, MembresiaPlan plan, Boolean aceptaAvisoCruce) {
        List<Membresia> vigentes = membresiaRepository.findVigentesPorAlumnoOrdenadas(alumno.getId());
        if (vigentes.stream().anyMatch(m -> m.getPlan() != null && m.getPlan().getId().equals(plan.getId()))) {
            throw new IllegalStateException(alumno.getNombre() + " ya tiene una membresia vigente del plan \"" + plan.getNombre()
                    + "\". Para extenderla usa Renovar.");
        }
        if (vigentes.isEmpty()) return false;
        if (!Boolean.TRUE.equals(aceptaAvisoCruce)) {
            String otras = vigentes.stream().map(Membresia::getPlanNombreSnapshot).filter(Objects::nonNull).distinct()
                    .map(n -> "«" + n + "»").collect(Collectors.joining(", "));
            throw new FieldConflictException(CAMPO_AVISO, alumno.getNombre() + " ya tiene la membresia " + otras
                    + ". Comentale que valide que los horarios de las clases de ambas no se crucen, o que considere tomarlas "
                    + "en otra instalacion, y marca la casilla de que se lo explicaste.");
        }
        return true;
    }

    /**
     * Tienda en linea: no hay sesion, la persona se identifica por su CORREO (alumnos del centro y
     * apartados pendientes con ese correo). No por telefono: en un gimnasio es comun que los hijos
     * tengan registrado el de su mama o papa, y se juntarian las membresias de toda la familia.
     * Devuelve true si el aviso aplico y se acepto. Los mensajes no nombran los planes de la
     * persona: cualquiera puede escribir un correo ajeno.
     */
    public boolean validarApartadoPublico(Centro centro, MembresiaPlan plan, String email, Boolean aceptaAvisoCruce) {
        String e = email == null ? "" : email.trim();
        if (e.isEmpty()) return false;
        Stream<Long> planesVigentes = alumnoRepository.buscarCoincidencias(centro.getId(), e, "", "",
                        PageRequest.of(0, MAX_ALUMNOS_POR_CONTACTO)).stream()
                .flatMap(a -> membresiaRepository.findVigentesPorAlumnoOrdenadas(a.getId()).stream())
                .map(m -> m.getPlan() != null ? m.getPlan().getId() : null);
        Stream<Long> planesApartados = apartadoPlanRepository.pendientesPorContacto(centro.getId(), e, "").stream()
                .map(a -> a.getPlan() != null ? a.getPlan().getId() : null);
        List<Long> planes = Stream.concat(planesVigentes, planesApartados).filter(Objects::nonNull).toList();

        if (planes.contains(plan.getId())) {
            throw new IllegalStateException("Ya tienes este plan activo o apartado en " + centro.getNombre()
                    + ". Si quieres extenderlo, pide la renovacion en recepcion.");
        }
        if (planes.isEmpty()) return false;
        if (!Boolean.TRUE.equals(aceptaAvisoCruce)) {
            throw new FieldConflictException(CAMPO_AVISO, "Ya tienes otra membresia activa o apartada en " + centro.getNombre()
                    + ". Valida en recepcion que los horarios de las clases de ambas no se crucen, o considera tomarlas en otra instalacion.");
        }
        return true;
    }
}
