package com.nexora.sport.service;

import com.nexora.sport.dto.AlumnoDto;
import com.nexora.sport.dto.AlumnoRequest;
import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.Alumno;
import com.nexora.sport.model.Disciplina;
import com.nexora.sport.model.EstadoAlumno;
import com.nexora.sport.model.Sucursal;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.AlumnoRepository;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.DisciplinaRepository;
import com.nexora.sport.repository.SucursalRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashSet;
import com.nexora.sport.util.Telefono;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AlumnoService {

    private static final Set<String> FOTO_TIPOS_PERMITIDOS = Set.of("image/png", "image/jpeg", "image/webp");
    private static final long FOTO_TAMANIO_MAXIMO = 5L * 1024 * 1024; // 5MB

    private final AlumnoRepository alumnoRepository;
    private final DisciplinaRepository disciplinaRepository;
    private final CentroRepository centroRepository;
    private final SucursalRepository sucursalRepository;
    private final TenantScope tenantScope;
    private final FileStorageService fileStorageService;
    private final ApartadoPdfService apartadoPdfService;
    private final MailService mailService;
    private final NotificacionService notificacionService;
    private final AlcanceInstructorService alcanceInstructor;
    private final EnlaceMisClases enlaceMisClases;
    private final String frontendUrl;

    public AlumnoService(AlumnoRepository alumnoRepository, DisciplinaRepository disciplinaRepository,
                          CentroRepository centroRepository, SucursalRepository sucursalRepository,
                          TenantScope tenantScope, FileStorageService fileStorageService,
                          ApartadoPdfService apartadoPdfService, MailService mailService,
                          NotificacionService notificacionService, AlcanceInstructorService alcanceInstructor,
                          EnlaceMisClases enlaceMisClases,
                          @org.springframework.beans.factory.annotation.Value("${app.frontend.url}") String frontendUrl) {
        this.frontendUrl = frontendUrl == null ? "" : frontendUrl.replaceAll("/+$", "");
        this.enlaceMisClases = enlaceMisClases;
        this.notificacionService = notificacionService;
        this.alcanceInstructor = alcanceInstructor;
        this.alumnoRepository = alumnoRepository;
        this.disciplinaRepository = disciplinaRepository;
        this.centroRepository = centroRepository;
        this.sucursalRepository = sucursalRepository;
        this.tenantScope = tenantScope;
        this.fileStorageService = fileStorageService;
        this.apartadoPdfService = apartadoPdfService;
        this.mailService = mailService;
    }

    /** Los alumnos ya NO estan ligados a una sucursal especifica (seccion 27 del encargo
     * de jerarquias): a que sucursal(es) "pertenecen" lo determinan las clases/disciplinas
     * de su membresia, no un campo fijo. Por eso listar() y buscarEnAlcance() ya solo
     * acotan por Centro -- cualquier Admin/Operativo del centro puede ver/gestionar
     * cualquier alumno, sin importar en que sucursal se inscribio originalmente. */
    @Transactional(readOnly = true)
    public PageResponse<AlumnoDto> listar(Usuario actor, String q, String estado, Long disciplinaId,
                                          Boolean credito, Pageable pageable) {
        Long centroId = tenantScope.scopeId(actor);
        var instructor = alcanceInstructor.instructorAcotado(actor);
        if (instructor.isPresent()) {
            // Un instructor solo ve a los alumnos registrados a sus clases (sin los filtros de gestion).
            return PageResponse.of(alcanceInstructor.alumnosDeClases(centroId,
                    alcanceInstructor.clasesActivas(instructor.get()), q, pageable), this::toDto);
        }
        String texto = q == null ? "" : q.trim();
        EstadoAlumno estadoEnum = null;
        if (estado != null && !estado.isBlank()) {
            try { estadoEnum = EstadoAlumno.valueOf(estado.trim().toUpperCase()); } catch (IllegalArgumentException ignored) { }
        }
        var page = alumnoRepository.buscarConFiltros(centroId, texto, texto.replaceAll("\\D", ""),
                estadoEnum, credito, disciplinaId, pageable);
        return PageResponse.of(page, this::toDto);
    }

    public Alumno buscar(Long id) {
        return alumnoRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
    }

    /** Nunca devuelve un alumno de otro Centro (evita que alguien cruce de tenant
     * adivinando el id) -- ya no acota por sucursal, ver nota de arriba. */
    private Alumno buscarEnAlcance(Usuario actor, Long id) {
        Alumno alumno = buscar(id);
        Long centroId = tenantScope.scopeId(actor);
        if (alumno.getCentro() == null || !alumno.getCentro().getId().equals(centroId)) {
            throw new ResourceNotFoundException("Alumno no encontrado");
        }
        assertVisibleParaInstructor(actor, centroId, alumno);
        return alumno;
    }

    /** Un instructor no puede abrir a un alumno que no este registrado a sus clases. */
    private void assertVisibleParaInstructor(Usuario actor, Long centroId, Alumno alumno) {
        var instructor = alcanceInstructor.instructorAcotado(actor);
        if (instructor.isPresent() && !alcanceInstructor.esAlumnoDeSusClases(instructor.get(), centroId, alumno.getId())) {
            throw new ResourceNotFoundException("Alumno no encontrado");
        }
    }

    @Transactional(readOnly = true)
    public AlumnoDto obtener(Usuario actor, Long id) {
        return toDto(buscarEnAlcance(actor, id));
    }

    @Transactional
    public AlumnoDto crear(Usuario actor, AlumnoRequest request) {
        alcanceInstructor.assertNoEsInstructor(actor);
        Long centroId = tenantScope.scopeId(actor);
        Alumno alumno = new Alumno();
        alumno.setCentro(centroRepository.getReferenceById(centroId));
        alumno.setSucursal(resolverSucursal(centroId, request.sucursalId()));
        alumno.setCodigoQr(UUID.randomUUID().toString());
        alumno.setTokenMisClases(UUID.randomUUID().toString());
        aplicar(alumno, request);
        alumno = alumnoRepository.save(alumno);
        enviarQrPorCorreo(alumno);
        notificacionService.notificarAdminAlumnoNuevo(alumno);
        return toDto(alumno);
    }

    /** Solo al registrarse (no en cada edicion): manda el QR de asistencia al correo que
     * se capturo en el alta. Envio "best effort" (MailService#enviarConAdjunto es @Async
     * y nunca lanza) -- si no hay correo o el envio falla, el alumno igual queda creado. */
    private void enviarQrPorCorreo(Alumno alumno) {
        if (alumno.getEmail() == null || alumno.getEmail().isBlank()) return;
        // ApartadoPdfService#generarQr es un generador de QR generico (cualquier texto ->
        // PNG via ZXing); se reutiliza aqui aunque viva en un servicio nombrado para los
        // folletos de apartados, para no duplicar el boilerplate de ZXing.
        byte[] qrPng = apartadoPdfService.generarQr(alumno.getCodigoQr());
        String nombreCentro = alumno.getCentro().getNombre();
        String misClases = enlaceMisClases.de(alumno);
        String cuerpo = "Hola " + alumno.getNombre() + ",\n\n" +
                "Este es tu codigo QR personal de " + nombreCentro + ". Muestralo en recepcion (o pasalo por el " +
                "lector) para registrar tu asistencia y agilizar tus compras y clases.\n\n" +
                "Guardalo en tu telefono o imprimelo -- es unico e intransferible." +
                (misClases != null
                        ? "\n\nEn este enlace ves tus clases y puedes avisar si no vas a ir, para liberar tu lugar:\n" + misClases
                        : "");
        CorreoPlantilla.Marca marca = CorreoPlantilla.Marca.de(alumno.getCentro(), frontendUrl);
        String html = CorreoPlantilla.documento(marca, "Tu código QR de acceso",
                "Tu código QR personal de " + nombreCentro + ": muéstralo en recepción.",
                CorreoPlantilla.parrafo("Hola <b>" + CorreoPlantilla.esc(alumno.getNombre()) + "</b>,")
                + CorreoPlantilla.parrafo("Este es tu código QR personal de <b>" + CorreoPlantilla.esc(nombreCentro) + "</b>. "
                    + "Muéstralo en recepción (o pásalo por el lector) para registrar tu asistencia y agilizar tus compras y clases. "
                    + "Lo adjuntamos a este correo como imagen.")
                + CorreoPlantilla.aviso("Guárdalo en tu teléfono o imprímelo: es único e intransferible.")
                + (misClases != null
                    ? CorreoPlantilla.parrafo("Aquí ves tus clases y puedes avisar si no vas a ir, para liberar tu lugar:")
                      + CorreoPlantilla.boton(marca, "Ver mis clases", misClases)
                    : ""));
        mailService.enviarConAdjuntoHtml(MailService.Remitente.de(alumno.getCentro()), alumno.getEmail(),
                "Tu código QR de acceso — " + nombreCentro, cuerpo, html, "codigo-qr.png", qrPng);
    }

    /** Resuelve un alumno por su QR (ver Alumno#codigoQr) para Asistencia/POS/formularios
     * de busqueda -- un lector fisico "escribe" el token + Enter, igual que un codigo de
     * barras (ver InventarioService/InstructorService). Nunca cruza de Centro. */
    @Transactional(readOnly = true)
    public AlumnoDto buscarPorQr(Usuario actor, String codigoQr) {
        Alumno alumno = alumnoRepository.findByCodigoQrAndDeletedAtIsNull(normalizarQr(codigoQr))
                .orElseThrow(() -> new ResourceNotFoundException("Ningun alumno tiene ese codigo QR"));
        Long centroId = tenantScope.scopeId(actor);
        if (alumno.getCentro() == null || !alumno.getCentro().getId().equals(centroId)) {
            throw new ResourceNotFoundException("Ningun alumno tiene ese codigo QR");
        }
        try {
            assertVisibleParaInstructor(actor, centroId, alumno);
        } catch (ResourceNotFoundException e) {
            throw new ResourceNotFoundException("Ese alumno no esta registrado a tus clases");
        }
        return toDto(alumno);
    }

    /** Los lectores USB vienen configurados como teclado de EE.UU.: en una PC con teclado en
     * espanol el guion del UUID llega como ' (u otro simbolo) y a veces en mayusculas. Si
     * quitando todo lo que no es hexadecimal quedan los 32 caracteres de un UUID, se rearma
     * con sus guiones; si no, se busca tal cual (sin espacios). */
    static String normalizarQr(String codigoQr) {
        String limpio = codigoQr == null ? "" : codigoQr.trim();
        String hex = limpio.toLowerCase().replaceAll("[^0-9a-f]", "");
        if (hex.length() != 32) return limpio;
        return hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-" + hex.substring(12, 16) + "-"
                + hex.substring(16, 20) + "-" + hex.substring(20);
    }

    /** Por si se pierde/daña la credencial impresa: invalida el QR anterior (deja de
     * servir de inmediato) y emite uno nuevo. */
    @Transactional
    public AlumnoDto regenerarQr(Usuario actor, Long id) {
        alcanceInstructor.assertNoEsInstructor(actor);
        Alumno alumno = buscarEnAlcance(actor, id);
        alumno.setCodigoQr(UUID.randomUUID().toString());
        return toDto(alumnoRepository.save(alumno));
    }

    @Transactional
    public AlumnoDto actualizar(Usuario actor, Long id, AlumnoRequest request) {
        alcanceInstructor.assertNoEsInstructor(actor);
        Long centroId = tenantScope.scopeId(actor);
        Alumno alumno = buscarEnAlcance(actor, id);
        alumno.setSucursal(resolverSucursal(centroId, request.sucursalId()));
        aplicar(alumno, request);
        return toDto(alumnoRepository.save(alumno));
    }

    @Transactional
    public void desactivar(Usuario actor, Long id) {
        alcanceInstructor.assertNoEsInstructor(actor);
        Alumno alumno = buscarEnAlcance(actor, id);
        alumno.setEstado(EstadoAlumno.INACTIVO);
        alumno.setFechaBaja(java.time.LocalDateTime.now());
        alumnoRepository.save(alumno);
    }

    @Transactional
    public AlumnoDto subirFoto(Usuario actor, Long id, MultipartFile file) {
        alcanceInstructor.assertNoEsInstructor(actor);
        Alumno alumno = buscarEnAlcance(actor, id);
        String rutaAnterior = alumno.getFotoUrl();
        String ruta = fileStorageService.guardar("alumnos", alumno.getId(), file, FOTO_TIPOS_PERMITIDOS, FOTO_TAMANIO_MAXIMO);
        alumno.setFotoUrl(ruta);
        alumno = alumnoRepository.save(alumno);
        if (rutaAnterior != null) fileStorageService.eliminar(rutaAnterior);
        return toDto(alumno);
    }

    /** Puramente informativo (p. ej. "donde se registro"): ya no se usa para control de
     * acceso (ver nota en listar()/buscarEnAlcance()), asi que solo valida que la
     * sucursal elegida (si eligieron alguna) sea del mismo Centro. */
    private Sucursal resolverSucursal(Long centroId, Long sucursalIdSolicitada) {
        if (sucursalIdSolicitada == null) return null;
        Sucursal s = sucursalRepository.findById(sucursalIdSolicitada).orElseThrow(() -> new ResourceNotFoundException("Sucursal no encontrada"));
        if (!s.getCentro().getId().equals(centroId)) {
            throw new ResourceNotFoundException("Sucursal no encontrada");
        }
        return s;
    }

    /** Reglas en ReglaTelefonoAlumno. Si el numero no cambia no se revisa que sea unico: los repetidos de
     * antes de la regla se pueden seguir editando (salvo que deje de ser menor o de compartir). */
    private void aplicarTelefono(Alumno alumno, AlumnoRequest r) {
        boolean menor = Boolean.TRUE.equals(r.menorDeEdad());
        boolean comparte = menor && Boolean.TRUE.equals(r.telefonoCompartido());
        ReglaTelefonoAlumno.validarEdad(r.fechaNacimiento(), menor, r.tutorNombre(), java.time.LocalDate.now());
        ReglaTelefonoAlumno.validarCapturado(r.telefono(), menor);
        String clave = Telefono.clave(r.telefono());
        boolean cambia = !clave.equals(Telefono.clave(alumno.getTelefono()));
        if (cambia || menor != alumno.isMenorDeEdad() || comparte != alumno.isTelefonoCompartido()) {
            ReglaTelefonoAlumno.validarUnico(r.telefono(), menor, comparte,
                    alumnoRepository.conTelefono(alumno.getCentro().getId(), clave).stream()
                            .filter(a -> !a.getId().equals(alumno.getId())).toList());
            alumno.setTelefonoClave(menor ? null : clave);
        }
        alumno.setTelefono(r.telefono());
        alumno.setMenorDeEdad(menor);
        alumno.setTutorNombre(menor ? r.tutorNombre().trim() : null);
        alumno.setTutorFechaNacimiento(menor ? r.tutorFechaNacimiento() : null);
        alumno.setTelefonoCompartido(comparte);
    }

    private void aplicar(Alumno alumno, AlumnoRequest request) {
        alumno.setNombre(request.nombre());
        alumno.setFechaNacimiento(request.fechaNacimiento());
        aplicarTelefono(alumno, request);
        alumno.setEmail(request.email());
        alumno.setContactoEmergenciaNombre(request.contactoEmergenciaNombre());
        alumno.setContactoEmergenciaTelefono(request.contactoEmergenciaTelefono());
        alumno.setObservaciones(request.observaciones());
        if (request.estado() != null) {
            EstadoAlumno nuevoEstado = EstadoAlumno.valueOf(request.estado());
            // Registra el momento de la baja mas reciente; no se limpia al reactivarse (ver Alumno#fechaBaja).
            if (nuevoEstado != EstadoAlumno.ACTIVO && alumno.getEstado() == EstadoAlumno.ACTIVO) {
                alumno.setFechaBaja(java.time.LocalDateTime.now());
            }
            alumno.setEstado(nuevoEstado);
        }
        Set<Disciplina> disciplinas = new HashSet<>();
        if (request.disciplinaIds() != null) {
            request.disciplinaIds().forEach(id -> disciplinas.add(disciplinaRepository.getReferenceById(id)));
        }
        alumno.setDisciplinas(disciplinas);
    }

    public AlumnoDto toDto(Alumno a) {
        return new AlumnoDto(
                a.getId(),
                a.getSucursal() != null ? a.getSucursal().getId() : null,
                a.getSucursal() != null ? a.getSucursal().getNombre() : null,
                a.getNombre(), a.getFechaNacimiento(), a.getTelefono(), a.getEmail(),
                a.getContactoEmergenciaNombre(), a.getContactoEmergenciaTelefono(), a.getFotoUrl(), a.getCodigoQr(),
                a.getObservaciones(), a.getEstado().name(), a.getFechaIngreso(),
                a.getDisciplinas().stream().map(Disciplina::getId).collect(Collectors.toSet()),
                a.getDisciplinas().stream().map(Disciplina::getNombre).collect(Collectors.toSet()),
                a.isCreditoAutorizado(), a.isMenorDeEdad(), a.getTutorNombre(), a.getTutorFechaNacimiento(), a.isTelefonoCompartido()
        );
    }
}
