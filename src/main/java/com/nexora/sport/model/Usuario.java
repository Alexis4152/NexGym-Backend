package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "usuarios")
@Getter
@Setter
public class Usuario implements UserDetails {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id")
    private Centro centro;

    /** Alcance por sucursal (nivel ADMIN/OPERATIVO tipico): sucursal "hogar". Sin
     * sucursal Y sin sucursalesAdicionales = todas las sucursales del centro. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sucursal_id")
    private Sucursal sucursal;

    /** Sucursales adicionales que un ADMIN/OPERATIVO (gerente, recepcionista, etc.)
     * tambien puede ver/operar, ademas de su sucursal "hogar" -- el Dueno se las asigna.
     * Aditivo: un usuario de una sola sucursal deja esto vacio y todo sigue igual. */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "usuario_sucursales_adicionales",
            joinColumns = @JoinColumn(name = "usuario_id"),
            inverseJoinColumns = @JoinColumn(name = "sucursal_id"))
    private Set<Sucursal> sucursalesAdicionales = new HashSet<>();

    /**
     * Centros adicionales que un SUPERVISOR (Dueno) puede tambien administrar,
     * ademas de su centro "hogar" (campo centro, arriba). Aditivo: un dueno de
     * un solo centro deja esto vacio y todo funciona exactamente igual que
     * antes (centro fijo, sin selector). Reutiliza el mismo mecanismo de
     * header X-Acting-Centro-Id + pantalla SelectCentro que ya usaba SUPER_ADMIN.
     */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "usuario_centros_adicionales",
            joinColumns = @JoinColumn(name = "usuario_id"),
            inverseJoinColumns = @JoinColumn(name = "centro_id"))
    private Set<Centro> centrosAdicionales = new HashSet<>();

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "role_id", nullable = false)
    private Rol rol;

    /** Excepciones puntuales sobre los permisos de su Rol (seccion 22 del encargo: sin crear un rol nuevo por una persona). */
    @ElementCollection(targetClass = Permiso.class, fetch = FetchType.EAGER)
    @CollectionTable(name = "usuario_permisos_extra", joinColumns = @JoinColumn(name = "usuario_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "permiso")
    private Set<Permiso> permisosExtra = new HashSet<>();

    @ElementCollection(targetClass = Permiso.class, fetch = FetchType.EAGER)
    @CollectionTable(name = "usuario_permisos_revocados", joinColumns = @JoinColumn(name = "usuario_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "permiso")
    private Set<Permiso> permisosRevocados = new HashSet<>();

    @Column(nullable = false, length = 150)
    private String nombre;

    @Column(nullable = false, unique = true, length = 150)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword = false;

    // null = todavia no los acepta: el frontend lo manda a la pantalla de aceptacion en su
    // primer login, igual que mustChangePassword (ver AuthService#aceptarTerminos). A los
    // usuarios que ya existian se les puso fecha una sola vez (MigracionesUnaVez).
    @Column(name = "terminos_aceptados_en")
    private LocalDateTime terminosAceptadosEn;

    @Column(name = "aviso_privacidad_aceptado_en")
    private LocalDateTime avisoPrivacidadAceptadoEn;

    // Fuerza bruta contra UNA cuenta (aunque venga de varias IPs): ver AuthService#login.
    // Nullable para que ddl-auto pueda agregar la columna a filas existentes; null = 0.
    @Column(name = "intentos_fallidos")
    private Integer intentosFallidos = 0;

    /** Con fecha futura, la cuenta está bloqueada por intentos fallidos (ver isAccountNonLocked). */
    @Column(name = "bloqueado_hasta")
    private LocalDateTime bloqueadoHasta;

    @Column(nullable = false)
    private boolean activo = true;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    // ---- UserDetails ----
    @Override
    @Transient
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + rol.getNombre().toUpperCase().replace(' ', '_')));
    }

    @Override
    @Transient
    public String getPassword() {
        return passwordHash;
    }

    @Override
    @Transient
    public String getUsername() {
        return email;
    }

    @Override
    @Transient
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    @Transient
    public boolean isAccountNonLocked() {
        // Spring Security lo revisa ANTES de comparar la contraseña: una cuenta bloqueada no
        // revela si la contraseña enviada era correcta. Inactivo/borrado va por isEnabled.
        return bloqueadoHasta == null || bloqueadoHasta.isBefore(LocalDateTime.now());
    }

    @Override
    @Transient
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    @Transient
    public boolean isEnabled() {
        return activo && deletedAt == null;
    }
}
