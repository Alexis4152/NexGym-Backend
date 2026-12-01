package com.nexora.sport.service;

import com.nexora.sport.dto.KioscoDtos.DispositivoDto;
import com.nexora.sport.dto.KioscoDtos.DispositivoRequest;
import com.nexora.sport.dto.KioscoDtos.InfoDto;
import com.nexora.sport.dto.KioscoDtos.VinculacionDto;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.DispositivoAcceso;
import com.nexora.sport.model.ModoLectura;
import com.nexora.sport.model.Sucursal;
import com.nexora.sport.model.TipoControlAcceso;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.DispositivoAccesoRepository;
import com.nexora.sport.repository.SucursalRepository;
import com.nexora.sport.security.TenantScope;
import com.nexora.sport.util.PasswordGenerator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Dispositivos de acceso (modo kiosco): alta por sucursal, codigo de vinculacion de un solo
 * uso, token del dispositivo (solo se guarda su hash) y revocacion. Los administra el Admin o
 * el Dueno, solo en las sucursales que maneja.
 */
@Service
public class DispositivoAccesoService {

    static final int MINUTOS_CODIGO = 30;
    private static final String LETRAS_CODIGO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final DispositivoAccesoRepository dispositivoRepository;
    private final SucursalRepository sucursalRepository;
    private final TenantScope tenantScope;

    public DispositivoAccesoService(DispositivoAccesoRepository dispositivoRepository,
                                    SucursalRepository sucursalRepository, TenantScope tenantScope) {
        this.dispositivoRepository = dispositivoRepository;
        this.sucursalRepository = sucursalRepository;
        this.tenantScope = tenantScope;
    }

    // ------------------------------------------------------------ administracion (personal)

    @Transactional(readOnly = true)
    public List<DispositivoDto> listar(Usuario actor) {
        assertAdmin(actor);
        return dispositivoRepository.findByCentroIdOrderByNombre(tenantScope.scopeId(actor)).stream()
                .filter(d -> tenantScope.sucursalPermite(actor, d.getSucursal().getId()))
                .map(this::toDto).toList();
    }

    /** Crea el dispositivo y devuelve su codigo para vincular la pantalla. */
    @Transactional
    public DispositivoDto crear(Usuario actor, DispositivoRequest request) {
        assertAdmin(actor);
        DispositivoAcceso d = new DispositivoAcceso();
        d.setCentro(sucursalDelActor(actor, request.sucursalId()).getCentro());
        aplicar(actor, d, request);
        d.setCreadoPor(actor);
        nuevoCodigo(d);
        return toDto(dispositivoRepository.save(d));
    }

    @Transactional
    public DispositivoDto actualizar(Usuario actor, Long id, DispositivoRequest request) {
        DispositivoAcceso d = delActor(actor, id);
        aplicar(actor, d, request);
        return toDto(dispositivoRepository.save(d));
    }

    /**
     * Nuevo codigo de vinculacion (p. ej. para cambiar la tableta). La pantalla vinculada
     * hasta ahora deja de funcionar en ese momento.
     */
    @Transactional
    public DispositivoDto regenerarCodigo(Usuario actor, Long id) {
        DispositivoAcceso d = delActor(actor, id);
        if (!d.isActivo()) throw new IllegalStateException("El dispositivo esta dado de baja");
        d.setTokenHash(null);
        d.setVinculadoEn(null);
        nuevoCodigo(d);
        return toDto(dispositivoRepository.save(d));
    }

    /** Baja: la pantalla deja de funcionar de inmediato. */
    @Transactional
    public void revocar(Usuario actor, Long id) {
        DispositivoAcceso d = delActor(actor, id);
        d.setActivo(false);
        d.setTokenHash(null);
        d.setCodigoVinculacion(null);
        d.setCodigoExpiraEn(null);
        d.setEnlace(null); // el enlace queda libre para otra pantalla
        dispositivoRepository.save(d);
    }

    // ------------------------------------------------------------ la pantalla (sin sesion)

    /** La pantalla canjea el codigo por su token. El codigo deja de servir. */
    @Transactional
    public VinculacionDto vincular(String codigo) {
        return vincular(codigo, null);
    }

    /** Con enlace (la pagina donde se abrio), el codigo tiene que ser de esa misma pantalla. */
    @Transactional
    public VinculacionDto vincular(String codigo, String enlace) {
        String limpio = codigo == null ? "" : codigo.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        DispositivoAcceso d = dispositivoRepository.findByCodigoVinculacionAndActivoTrue(limpio)
                .filter(x -> x.getCodigoExpiraEn() != null && x.getCodigoExpiraEn().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> new IllegalArgumentException("Código inválido o vencido. Pide uno nuevo en el sistema."));
        if (enlace != null && !enlace.isBlank() && !enlace.trim().equalsIgnoreCase(d.getEnlace())) {
            throw new IllegalArgumentException("Ese código es de otra pantalla («" + d.getNombre() + "»). "
                    + "Ábrela en su enlace o pide el código de esta pantalla.");
        }
        String token = PasswordGenerator.generateToken();
        d.setTokenHash(hash(token));
        d.setCodigoVinculacion(null);
        d.setCodigoExpiraEn(null);
        d.setVinculadoEn(LocalDateTime.now());
        d.setUltimoUso(LocalDateTime.now());
        dispositivoRepository.save(d);
        return new VinculacionDto(token, info(d));
    }

    /** El dispositivo de un token vigente; si no, el mismo error para todo (no revela nada). */
    @Transactional(readOnly = true)
    public DispositivoAcceso autenticar(String token) {
        if (token == null || token.isBlank()) throw noVinculado();
        DispositivoAcceso d = dispositivoRepository.findByTokenHashAndActivoTrue(hash(token.trim()))
                .orElseThrow(DispositivoAccesoService::noVinculado);
        if (!d.getCentro().isActivo() || !d.getSucursal().isActivo()) throw noVinculado();
        return d;
    }

    public InfoDto info(DispositivoAcceso d) {
        return new InfoDto(d.getNombre(), d.getSucursal().getNombre(), d.getCentro().getNombre(), d.getCentro().getLogoUrl(),
                d.getModoLectura().name(), d.getCentro().getColorPrimario(), d.getEnlace());
    }

    /** Marca de una pantalla activa por su enlace (antes de vincularla). */
    @Transactional(readOnly = true)
    public com.nexora.sport.dto.KioscoDtos.PantallaDto pantalla(String enlace) {
        DispositivoAcceso d = dispositivoRepository.findByEnlaceAndActivoTrue(EnlacePantalla.normalizar(enlace))
                .filter(x -> x.getCentro().isActivo() && x.getSucursal().isActivo())
                .orElseThrow(() -> new ResourceNotFoundException("Esta pantalla de acceso no existe"));
        return new com.nexora.sport.dto.KioscoDtos.PantallaDto(d.getEnlace(), d.getNombre(), d.getSucursal().getNombre(),
                d.getCentro().getNombre(), d.getCentro().getLogoUrl(), d.getCentro().getColorPrimario());
    }

    // ------------------------------------------------------------ internos

    static DispositivoNoVinculadoException noVinculado() {
        return new DispositivoNoVinculadoException();
    }

    /** La pantalla debe volver a vincularse (token revocado, reemplazado o inexistente). */
    public static class DispositivoNoVinculadoException extends RuntimeException {
        public DispositivoNoVinculadoException() {
            super("Este dispositivo no está vinculado. Pide un código de vinculación en el sistema.");
        }
    }

    private void aplicar(Usuario actor, DispositivoAcceso d, DispositivoRequest request) {
        Sucursal sucursal = sucursalDelActor(actor, request.sucursalId());
        if (!sucursal.isActivo()) throw new IllegalArgumentException("La sucursal no está activa");
        d.setSucursal(sucursal);
        d.setNombre(request.nombre().trim());
        d.setTipoControl(request.tipoControl() == null || request.tipoControl().isBlank()
                ? TipoControlAcceso.PANTALLA : TipoControlAcceso.valueOf(request.tipoControl()));
        d.setModoLectura(request.modoLectura() == null || request.modoLectura().isBlank()
                ? ModoLectura.LECTOR : ModoLectura.valueOf(request.modoLectura()));
        d.setEnlace(enlaceValido(d, request.enlace(), sucursal));
    }

    /**
     * El enlace que pidio (normalizado) o, si lo dejo vacio, el nombre de la sucursal (con un
     * numero si ya esta tomado). Nunca una ruta del sistema ni el enlace de otra pantalla.
     */
    private String enlaceValido(DispositivoAcceso d, String pedido, Sucursal sucursal) {
        String enlace = EnlacePantalla.normalizar(pedido);
        if (enlace.isEmpty()) {
            if (d.getEnlace() != null) return d.getEnlace();
            String base = EnlacePantalla.normalizar(sucursal.getNombre());
            if (base.length() < EnlacePantalla.MIN || EnlacePantalla.problema(base) != null) base = "acceso-" + base;
            String candidato = base;
            for (int n = 2; enlaceOcupado(candidato, d); n++) candidato = base + "-" + n;
            return candidato;
        }
        String problema = EnlacePantalla.problema(enlace);
        if (problema != null) throw new IllegalArgumentException(problema);
        if (enlaceOcupado(enlace, d)) throw new IllegalArgumentException("El enlace «" + enlace + "» ya lo usa otra pantalla");
        return enlace;
    }

    private boolean enlaceOcupado(String enlace, DispositivoAcceso d) {
        return dispositivoRepository.findByEnlace(enlace).filter(x -> !x.getId().equals(d.getId())).isPresent();
    }

    private void nuevoCodigo(DispositivoAcceso d) {
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) sb.append(LETRAS_CODIGO.charAt(RANDOM.nextInt(LETRAS_CODIGO.length())));
        d.setCodigoVinculacion(sb.toString());
        d.setCodigoExpiraEn(LocalDateTime.now().plusMinutes(MINUTOS_CODIGO));
    }

    private Sucursal sucursalDelActor(Usuario actor, Long sucursalId) {
        Sucursal s = sucursalRepository.findById(sucursalId)
                .orElseThrow(() -> new ResourceNotFoundException("Sucursal no encontrada"));
        AlcanceCentro.exigir(s.getCentro(), tenantScope.scopeId(actor), "Sucursal no encontrada");
        if (!tenantScope.sucursalPermite(actor, s.getId())) throw new ResourceNotFoundException("Sucursal no encontrada");
        return s;
    }

    private DispositivoAcceso delActor(Usuario actor, Long id) {
        assertAdmin(actor);
        DispositivoAcceso d = dispositivoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Dispositivo no encontrado"));
        AlcanceCentro.exigir(d.getCentro(), tenantScope.scopeId(actor), "Dispositivo no encontrado");
        if (!tenantScope.sucursalPermite(actor, d.getSucursal().getId())) {
            throw new ResourceNotFoundException("Dispositivo no encontrado");
        }
        return d;
    }

    private void assertAdmin(Usuario actor) {
        if (!tenantScope.isAdminOSuperior(actor)) {
            throw new IllegalStateException("Solo un administrador puede configurar los dispositivos de acceso");
        }
    }

    static String hash(String token) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    DispositivoDto toDto(DispositivoAcceso d) {
        boolean codigoVigente = d.getCodigoVinculacion() != null && d.getCodigoExpiraEn() != null
                && d.getCodigoExpiraEn().isAfter(LocalDateTime.now());
        return new DispositivoDto(d.getId(), d.getNombre(), d.getSucursal().getId(), d.getSucursal().getNombre(),
                d.getTipoControl().name(), d.getModoLectura().name(), d.getTokenHash() != null, d.getVinculadoEn(), d.getUltimoUso(), d.isActivo(),
                codigoVigente ? d.getCodigoVinculacion() : null, codigoVigente ? d.getCodigoExpiraEn() : null, d.getEnlace());
    }
}
