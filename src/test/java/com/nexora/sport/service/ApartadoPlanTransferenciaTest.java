package com.nexora.sport.service;

import com.nexora.sport.dto.ConvertirApartadoPlanRequest;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Anticipo por transferencia: sin ingreso ni alta hasta validar el deposito, y con comprobante mostrado. */
class ApartadoPlanTransferenciaTest {

    private final CajaService caja = mock(CajaService.class);
    private final MembresiaService membresias = mock(MembresiaService.class);
    private ApartadoPlan apartado;
    private ApartadoPlanService service;
    private final Usuario actor = new Usuario();

    @BeforeEach
    void setUp() {
        ApartadoPlanRepository repo = mock(ApartadoPlanRepository.class);
        AlumnoRepository alumnos = mock(AlumnoRepository.class);
        TenantScope scope = mock(TenantScope.class);
        BloqueoFilas bloqueo = mock(BloqueoFilas.class);
        UsuarioRepository usuarios = mock(UsuarioRepository.class);
        service = new ApartadoPlanService(repo, mock(MembresiaPlanRepository.class), mock(MembresiaRepository.class),
                mock(CentroRepository.class), usuarios, alumnos, caja, mock(MailService.class), mock(AlumnoService.class),
                membresias, mock(NotificacionService.class), scope, mock(ReglaMembresiasDelAlumno.class),
                mock(FileStorageService.class), bloqueo, "http://localhost:5174");
        Centro centro = new Centro();
        centro.setId(1L);
        apartado = new ApartadoPlan();
        apartado.setId(5L);
        apartado.setCentro(centro);
        apartado.setMontoAnticipo(new BigDecimal("90"));
        apartado.setPlanNombreSnapshot("Mensual");
        apartado.setMetodoAnticipo(MetodoPago.TRANSFERENCIA);
        Alumno alumno = new Alumno();
        alumno.setId(7L);
        alumno.setCentro(centro);
        actor.setId(3L);
        when(scope.scopeId(any())).thenReturn(1L);
        when(repo.findById(5L)).thenReturn(Optional.of(apartado));
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(bloqueo.bloquear(eq(ApartadoPlan.class), eq(5L), anyString())).thenReturn(apartado);
        when(alumnos.findById(7L)).thenReturn(Optional.of(alumno));
        when(usuarios.getReferenceById(3L)).thenReturn(actor);
        MovimientoFinanciero mov = new MovimientoFinanciero();
        mov.setId(50L);
        when(caja.registrarIngresoDeApartadoPlan(any(), any(), any(), any())).thenReturn(mov);
        Membresia m = new Membresia();
        m.setId(9L);
        when(membresias.crearDesdeApartadoPlan(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(m);
    }

    @Test
    void sinValidarElDepositoNoSeDaDeAlta() {
        assertThrows(IllegalStateException.class, () -> service.convertir(5L, actor, alta(true)));
        verifyNoInteractions(membresias);
    }

    @Test
    void alValidarSeRegistraElIngresoUnaSolaVez() {
        assertTrue(service.validarAnticipo(5L, actor).anticipoValidado());
        assertEquals(50L, apartado.getMovimientoFinancieroId());
        assertThrows(IllegalStateException.class, () -> service.validarAnticipo(5L, actor));
        verify(caja, times(1)).registrarIngresoDeApartadoPlan(any(), any(), any(), eq(actor));
    }

    @Test
    void pideElComprobanteMostradoParaDarDeAlta() {
        apartado.setAnticipoValidadoEn(LocalDateTime.now());
        assertThrows(IllegalArgumentException.class, () -> service.convertir(5L, actor, alta(null)));
        assertTrue(service.convertir(5L, actor, alta(true)).comprobanteMostrado());
    }

    @Test
    void conTarjetaNoPideValidarNiComprobante() {
        apartado.setMetodoAnticipo(null); // apartados de antes
        assertEquals("CONVERTIDO", service.convertir(5L, actor, alta(null)).estado());
    }

    private ConvertirApartadoPlanRequest alta(Boolean comprobante) {
        return new ConvertirApartadoPlanRequest(7L, null, null, null, null, null, "EFECTIVO", null, null, comprobante, null, null, null, null);
    }
}
