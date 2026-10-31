package com.nexora.sport.service;

import com.nexora.sport.dto.DestinatariosReporteDto;
import com.nexora.sport.dto.DestinatariosReporteRequest;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.DestinatarioReporteCajaRepository;
import com.nexora.sport.repository.UsuarioRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

/**
 * A quien le llega el reporte de fin de dia de las cajas de un centro (homologado con
 * DemoPV#CashReportRecipientService). El dueño del centro lo recibe por default sin configurar
 * nada; el (o un SUPER_ADMIN) puede sumar usuarios del centro y correos libres, o dejar de
 * recibirlo. Si al final no queda nadie, se envia a los encargados (nivel ADMIN) del centro.
 */
@Service
public class DestinatariosReporteCajaService {

    // Lo que @Email deja pasar y no sirve (p. ej. "a@b" sin punto); mismo patron que el frontend.
    private static final Pattern EMAIL_RE = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final DestinatarioReporteCajaRepository destinatarioRepository;
    private final UsuarioRepository usuarioRepository;
    private final CentroRepository centroRepository;
    private final TenantScope tenantScope;

    public DestinatariosReporteCajaService(DestinatarioReporteCajaRepository destinatarioRepository,
                                           UsuarioRepository usuarioRepository, CentroRepository centroRepository,
                                           TenantScope tenantScope) {
        this.destinatarioRepository = destinatarioRepository;
        this.usuarioRepository = usuarioRepository;
        this.centroRepository = centroRepository;
        this.tenantScope = tenantScope;
    }

    @Transactional(readOnly = true)
    public DestinatariosReporteDto obtener(Usuario actor) {
        if (!tenantScope.isAdminOSuperior(actor)) throw new IllegalStateException("Solo un administrador puede ver esto");
        Centro centro = centro(actor);
        List<DestinatariosReporteDto.Persona> usuarios = new ArrayList<>();
        List<String> emails = new ArrayList<>();
        for (DestinatarioReporteCaja d : destinatarioRepository.findByCentroIdOrderByIdAsc(centro.getId())) {
            if (d.getUsuario() != null) usuarios.add(persona(d.getUsuario()));
            else if (d.getEmail() != null) emails.add(d.getEmail());
        }
        List<DestinatariosReporteDto.Persona> duenos = usuarioRepository
                .activosDelCentroConNivel(centro.getId(), NivelJerarquia.SUPERVISOR).stream().map(this::persona).toList();
        return new DestinatariosReporteDto(duenos, centro.isReporteCajaAlDueno(), usuarios, emails,
                new ArrayList<>(correos(centro)), tenantScope.isSupervisorOSuperior(actor));
    }

    /** Solo el dueño (o un SUPER_ADMIN) cambia los destinatarios. */
    @Transactional
    public DestinatariosReporteDto actualizar(DestinatariosReporteRequest req, Usuario actor) {
        if (!tenantScope.isSupervisorOSuperior(actor)) {
            throw new IllegalStateException("Solo el dueño del centro puede configurar los destinatarios");
        }
        Centro centro = centro(actor);
        Set<String> emails = new LinkedHashSet<>();
        for (String raw : req.emails() != null ? req.emails() : List.<String>of()) {
            String e = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            if (e.isEmpty()) continue;
            if (e.length() > 150 || !EMAIL_RE.matcher(e).matches()) {
                throw new IllegalStateException("El correo «" + raw + "» no tiene un formato valido");
            }
            emails.add(e);
        }
        List<Usuario> usuarios = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(req.usuarioIds() != null ? req.usuarioIds() : List.<Long>of())) {
            usuarios.add(usuarioRepository.findById(id)
                    .filter(u -> u.getDeletedAt() == null && u.isActivo()
                            && u.getCentro() != null && u.getCentro().getId().equals(centro.getId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado en este centro")));
        }
        centro.setReporteCajaAlDueno(req.alDueno() == null || req.alDueno());
        centroRepository.save(centro);
        destinatarioRepository.borrarDelCentro(centro.getId());
        for (Usuario u : usuarios) guardar(centro, u, null);
        for (String e : emails) guardar(centro, null, e);
        return obtener(actor);
    }

    /**
     * Correos a los que se manda el reporte: dueños (si no lo apago), usuarios configurados
     * (activos y con correo) y correos libres; si no queda ninguno, los encargados del centro.
     */
    @Transactional(readOnly = true)
    public Set<String> correos(Centro centro) {
        Set<String> result = new LinkedHashSet<>();
        if (centro.isReporteCajaAlDueno()) {
            for (Usuario u : usuarioRepository.activosDelCentroConNivel(centro.getId(), NivelJerarquia.SUPERVISOR)) {
                if (u.getEmail() != null) result.add(u.getEmail());
            }
        }
        for (DestinatarioReporteCaja d : destinatarioRepository.findByCentroIdOrderByIdAsc(centro.getId())) {
            Usuario u = d.getUsuario();
            if (u != null) {
                if (u.isActivo() && u.getDeletedAt() == null && u.getEmail() != null) result.add(u.getEmail());
            } else if (d.getEmail() != null) {
                result.add(d.getEmail());
            }
        }
        if (result.isEmpty()) {
            for (Usuario u : usuarioRepository.activosDelCentroConNivel(centro.getId(), NivelJerarquia.ADMIN)) {
                if (u.getEmail() != null) result.add(u.getEmail());
            }
        }
        return result;
    }

    private void guardar(Centro centro, Usuario usuario, String email) {
        DestinatarioReporteCaja d = new DestinatarioReporteCaja();
        d.setCentro(centro);
        d.setUsuario(usuario);
        d.setEmail(email);
        destinatarioRepository.save(d);
    }

    private Centro centro(Usuario actor) {
        return centroRepository.findById(tenantScope.scopeId(actor))
                .orElseThrow(() -> new ResourceNotFoundException("Centro no encontrado"));
    }

    private DestinatariosReporteDto.Persona persona(Usuario u) {
        return new DestinatariosReporteDto.Persona(u.getId(), u.getNombre(), u.getEmail());
    }
}
