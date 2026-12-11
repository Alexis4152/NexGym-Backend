package com.nexora.sport.service;

import com.nexora.sport.dto.AsistenciaDto;
import com.nexora.sport.dto.AsistenciaRequest;
import com.nexora.sport.dto.KioscoDtos.EscaneoRequest;
import com.nexora.sport.dto.KioscoDtos.ResultadoDto;
import com.nexora.sport.dto.OpcionesAsistenciaDto;
import com.nexora.sport.dto.OpcionesAsistenciaDto.MembresiaOpcion;
import com.nexora.sport.dto.OpcionesAsistenciaDto.Opcion;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Modo kiosco: que ve el alumno y que aviso le llega a recepcion en cada caso. */
class KioscoServiceTest {

    private static final String TOKEN = "token-del-dispositivo";
    private static final String QR = "11111111-2222-3333-4444-555555555555";

    private DispositivoAccesoService dispositivoService;
    private AsistenciaService asistenciaService;
    private AlumnoRepository alumnoRepository;
    private MembresiaRepository membresiaRepository;
    private MembresiaService membresiaService;
    private EventoAccesoRepository eventoRepository;
    private KioscoService service;
    private Alumno ana;
    private DispositivoAcceso dispositivo;

    @BeforeEach
    void setUp() {
        dispositivoService = mock(DispositivoAccesoService.class);
        asistenciaService = mock(AsistenciaService.class);
        alumnoRepository = mock(AlumnoRepository.class, Mockito.withSettings().strictness(Strictness.LENIENT));
        membresiaRepository = mock(MembresiaRepository.class);
        membresiaService = mock(MembresiaService.class);
        eventoRepository = mock(EventoAccesoRepository.class);
        AsistenciaRepository asistenciaRepository = mock(AsistenciaRepository.class);

        Centro centro = new Centro();
        centro.setId(1L);
        centro.setNombre("Gym");
        Sucursal sucursal = new Sucursal();
        sucursal.setId(2L);
        sucursal.setNombre("Centro");
        sucursal.setCentro(centro);
        dispositivo = new DispositivoAcceso();
        dispositivo.setId(3L);
        dispositivo.setCentro(centro);
        dispositivo.setSucursal(sucursal);
        dispositivo.setNombre("Entrada");
        when(dispositivoService.autenticar(TOKEN)).thenReturn(dispositivo);

        ana = new Alumno();
        ana.setId(10L);
        ana.setNombre("Ana Sofía López");
        ana.setCentro(centro);
        when(alumnoRepository.findByCodigoQrAndDeletedAtIsNull(QR)).thenReturn(Optional.of(ana));

        when(asistenciaService.registrarDispositivo(any(), any())).thenReturn(asistencia(null));
        Asistencia hoy = new Asistencia();
        Clase box = new Clase();
        box.setId(20L);
        hoy.setClase(box);
        hoy.setHora(LocalTime.of(7, 2));
        when(asistenciaRepository.findByAlumnoIdAndFecha(eq(10L), any())).thenReturn(List.of(hoy));

        service = new KioscoService(dispositivoService, asistenciaService, alumnoRepository, membresiaRepository,
                membresiaService, mock(ClaseRepository.class), asistenciaRepository, mock(InscripcionClaseRepository.class),
                eventoRepository, mock(DispositivoAccesoRepository.class), mock(CentroRepository.class),
                mock(SucursalRepository.class), mock(CreditoService.class), mock(TenantScope.class), mock(PlatformTransactionManager.class));
    }

    private ResultadoDto escanear() {
        return service.escanear(TOKEN, new EscaneoRequest(QR, null, null, null));
    }

    private void opciones(Opcion... ops) {
        when(asistenciaService.opcionesDispositivo(dispositivo, 10L))
                .thenReturn(new OpcionesAsistenciaDto(10L, ana.getNombre(), null, List.of(ops), null));
    }

    private EventoAcceso evento() {
        ArgumentCaptor<EventoAcceso> c = ArgumentCaptor.forClass(EventoAcceso.class);
        verify(eventoRepository).save(c.capture());
        return c.getValue();
    }

    @Test
    void conSuHorarioFijoEntraYSeLeDaLaBienvenida() {
        opciones(clase(20L, "Box", true, false, 5L, null));
        ResultadoDto r = escanear();
        assertEquals("ENTRADA", r.tipo());
        assertEquals("¡Hola, Ana!", r.titulo());
        assertTrue(r.mensaje().contains("Box"));
        assertTrue(r.abrir());
        ArgumentCaptor<AsistenciaRequest> req = ArgumentCaptor.forClass(AsistenciaRequest.class);
        verify(asistenciaService).registrarDispositivo(eq(dispositivo), req.capture());
        assertEquals(20L, req.getValue().claseId());
        assertNull(req.getValue().modoInscripcion());
        assertEquals(ResultadoAcceso.ENTRADA, evento().getResultado());
    }

    @Test
    void enOtroHorarioConLugarEntraSoloHoyYDebePasarARecepcion() {
        opciones(clase(21L, "Box", false, false, 3L, null));
        ResultadoDto r = escanear();
        assertEquals("ENTRADA_FUERA_HORARIO", r.tipo());
        assertTrue(r.indicacion().contains("recepción"));
        ArgumentCaptor<AsistenciaRequest> req = ArgumentCaptor.forClass(AsistenciaRequest.class);
        verify(asistenciaService).registrarDispositivo(eq(dispositivo), req.capture());
        assertEquals("SOLO_HOY", req.getValue().modoInscripcion());
        EventoAcceso e = evento();
        assertEquals(ResultadoAcceso.ENTRADA_FUERA_HORARIO, e.getResultado());
        assertTrue(e.isRequiereAtencion());
    }

    @Test
    void conVariasOpcionesLePideElegirSinRegistrarNada() {
        opciones(clase(20L, "Box", true, false, 5L, null), libre(4L, "Gimnasio"));
        ResultadoDto r = escanear();
        assertEquals("ELEGIR", r.tipo());
        assertEquals(2, r.opciones().size());
        verify(asistenciaService, never()).registrarDispositivo(any(), any());
        verify(eventoRepository, never()).save(any());
    }

    @Test
    void registraLaOpcionQueEligio() {
        opciones(clase(20L, "Box", true, false, 5L, null), libre(4L, "Gimnasio"));
        service.escanear(TOKEN, new EscaneoRequest(QR, null, 4L, 30L));
        ArgumentCaptor<AsistenciaRequest> req = ArgumentCaptor.forClass(AsistenciaRequest.class);
        verify(asistenciaService).registrarDispositivo(eq(dispositivo), req.capture());
        assertEquals(4L, req.getValue().disciplinaId());
        assertNull(req.getValue().claseId());
    }

    @Test
    void claseLlenaSinSerSuHorarioSeRechaza() {
        opciones(clase(21L, "Box", false, false, 0L, "Clase llena (10 lugares)"));
        ResultadoDto r = escanear();
        assertEquals("RECHAZADO", r.tipo());
        assertEquals("Clase llena", r.titulo());
        assertFalse(r.abrir());
        verify(asistenciaService, never()).registrarDispositivo(any(), any());
        assertTrue(evento().isRequiereAtencion());
    }

    @Test
    void siYaEntroHoyLoAvisaSinRegistrarOtraVez() {
        Opcion ya = new Opcion(20L, 4L, "Box", false, "LUNES", LocalTime.of(7, 0), LocalTime.of(8, 0), "Centro", null,
                List.of(membresia(30L)), true, "Ya registró su asistencia de hoy", true, false, false, 5L, 10);
        opciones(ya);
        ResultadoDto r = escanear();
        assertEquals("YA_REGISTRADO", r.tipo());
        assertTrue(r.mensaje().contains("7:02"));
        verify(asistenciaService, never()).registrarDispositivo(any(), any());
        assertFalse(evento().isRequiereAtencion());
    }

    @Test
    void conAdeudoNoSeMuestraElMontoEnPantalla() {
        opciones(clase(20L, "Box", true, false, 5L, "Tiene saldo pendiente de $450 y este centro no permite el acceso con adeudo"));
        ResultadoDto r = escanear();
        assertEquals("Tienes un pago pendiente", r.titulo());
        assertFalse((r.titulo() + r.mensaje() + r.indicacion()).contains("450"));
        assertTrue(evento().getDetallePersonal().contains("$450"));
    }

    @Test
    void membresiaVencidaDiceLaFecha() {
        when(asistenciaService.opcionesDispositivo(dispositivo, 10L))
                .thenReturn(new OpcionesAsistenciaDto(10L, ana.getNombre(), null, List.of(), "Ana no tiene una membresía vigente"));
        when(membresiaService.usablesHoy(ana)).thenReturn(List.of());
        Membresia vencida = new Membresia();
        vencida.setEstado(EstadoMembresia.VENCIDA);
        vencida.setFechaFin(LocalDate.of(2026, 11, 12));
        when(membresiaRepository.findByAlumnoIdOrderByFechaInicioDesc(10L)).thenReturn(List.of(vencida));
        ResultadoDto r = escanear();
        assertEquals("Tu membresía venció el 12/11/2026", r.titulo());
        assertTrue(r.indicacion().contains("recepción"));
    }

    @Test
    void alumnoInactivoSeRechaza() {
        ana.setEstado(EstadoAlumno.INACTIVO);
        ResultadoDto r = escanear();
        assertEquals("Tu cuenta está inactiva", r.titulo());
        verify(asistenciaService, never()).opcionesDispositivo(any(), any());
    }

    @Test
    void codigoDesconocidoSeRechazaYAvisaARecepcion() {
        ResultadoDto r = service.escanear(TOKEN, new EscaneoRequest("no-existe", null, null, null));
        assertEquals("No reconocimos tu código", r.titulo());
        EventoAcceso e = evento();
        assertNull(e.getAlumno());
        assertTrue(e.isRequiereAtencion());
    }

    @Test
    void alumnoDeOtroCentroEsCodigoDesconocido() {
        Centro otro = new Centro();
        otro.setId(9L);
        ana.setCentro(otro);
        assertEquals("No reconocimos tu código", escanear().titulo());
    }

    @Test
    void siElRegistroFallaSeRechazaYQuedaElAviso() {
        opciones(clase(21L, "Box", false, false, 1L, null));
        when(asistenciaService.registrarDispositivo(any(), any()))
                .thenThrow(new IllegalStateException("La clase de Box de las 7:00 está llena"));
        ResultadoDto r = escanear();
        assertEquals("RECHAZADO", r.tipo());
        assertEquals(ResultadoAcceso.RECHAZADO, evento().getResultado());
    }

    @Test
    void dispositivoNoVinculadoNoHaceNada() {
        when(dispositivoService.autenticar("otro")).thenThrow(new DispositivoAccesoService.DispositivoNoVinculadoException());
        assertThrows(DispositivoAccesoService.DispositivoNoVinculadoException.class,
                () -> service.escanear("otro", new EscaneoRequest(QR, null, null, null)));
        verifyNoInteractions(asistenciaService);
    }

    @Test
    void primerNombre() {
        assertEquals("Ana", KioscoService.primerNombre("  Ana Sofía López "));
        assertEquals("", KioscoService.primerNombre(null));
    }

    // ------------------------------------------------------------ datos

    private static MembresiaOpcion membresia(Long id) {
        return new MembresiaOpcion(id, "Mensual", "MENSUAL", null, LocalDate.now().plusDays(20), BigDecimal.ZERO);
    }

    private static Opcion clase(Long id, String disciplina, boolean fijo, boolean reservada, Long lugares, String bloqueo) {
        boolean requiere = !fijo && !reservada;
        return new Opcion(id, 4L, disciplina, false, "LUNES", LocalTime.of(7, 0), LocalTime.of(8, 0), "Centro", "Luis",
                List.of(membresia(30L)), false, bloqueo, fijo, reservada, requiere, lugares, 10);
    }

    private static Opcion libre(Long disciplinaId, String nombre) {
        return new Opcion(null, disciplinaId, nombre, true, null, null, null, null, null,
                List.of(membresia(30L)), false, null, false, false, false, null, null);
    }

    private static AsistenciaDto asistencia(Integer clasesRestantes) {
        return new AsistenciaDto(99L, 10L, "Ana Sofía López", 4L, "Box", 20L, LocalDate.now(), LocalTime.now(),
                "07:00-08:00", "Mensual", clasesRestantes, "HORARIO_FIJO", true, null);
    }
}
