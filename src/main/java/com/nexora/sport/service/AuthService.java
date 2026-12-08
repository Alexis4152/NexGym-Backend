package com.nexora.sport.service;

import com.nexora.sport.dto.auth.LoginRequest;
import com.nexora.sport.dto.auth.LoginResponse;
import com.nexora.sport.model.PasswordResetToken;
import com.nexora.sport.model.RefreshToken;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.PasswordResetTokenRepository;
import com.nexora.sport.repository.RefreshTokenRepository;
import com.nexora.sport.repository.UsuarioRepository;
import com.nexora.sport.security.JwtTokenProvider;
import com.nexora.sport.util.PasswordGenerator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final UsuarioRepository usuarioRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final PasswordEncoder passwordEncoder;
    private final MailService mailService;
    private final UsuarioService usuarioService;
    private final VentanaMantenimientoService ventanaMantenimientoService;

    // Complementa el límite por IP (RateLimitInterceptor): ese frena probar muchas cuentas desde
    // una IP; este, el ataque contra UNA cuenta repartido entre varias IPs.
    private static final int MAX_INTENTOS_FALLIDOS = 5;
    private static final int MINUTOS_BLOQUEO = 15;

    @Value("${app.jwt.refresh-token-expiration-hours}")
    private long refreshHours;

    @Value("${app.frontend.url}")
    private String frontendUrl;

    public AuthService(AuthenticationManager authenticationManager, UsuarioRepository usuarioRepository,
                        RefreshTokenRepository refreshTokenRepository,
                        PasswordResetTokenRepository passwordResetTokenRepository,
                        JwtTokenProvider jwtTokenProvider, PasswordEncoder passwordEncoder,
                        MailService mailService, UsuarioService usuarioService,
                        VentanaMantenimientoService ventanaMantenimientoService) {
        this.authenticationManager = authenticationManager;
        this.usuarioRepository = usuarioRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.jwtTokenProvider = jwtTokenProvider;
        this.passwordEncoder = passwordEncoder;
        this.mailService = mailService;
        this.usuarioService = usuarioService;
        this.ventanaMantenimientoService = ventanaMantenimientoService;
    }

    public record LoginResult(LoginResponse response, String refreshToken) {}

    // noRollbackFor: el intento fallido se guarda y luego se relanza BadCredentialsException;
    // sin esto, la excepción revertiría el contador junto con todo lo demás.
    @Transactional(noRollbackFor = BadCredentialsException.class)
    public LoginResult login(LoginRequest request) {
        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.email(), request.password()));
        } catch (LockedException e) {
            String espera = usuarioRepository.findByEmailAndDeletedAtIsNull(request.email())
                    .map(Usuario::getBloqueadoHasta)
                    .map(hasta -> "Intenta de nuevo en " + Math.max(1, Duration.between(LocalDateTime.now(), hasta).toMinutes() + 1) + " minuto(s).")
                    .orElse("Intenta de nuevo más tarde.");
            throw new IllegalStateException("Cuenta bloqueada temporalmente por varios intentos fallidos. " + espera);
        } catch (DisabledException e) {
            throw new IllegalStateException("Tu cuenta está desactivada. Contacta a tu administrador.");
        } catch (BadCredentialsException e) {
            registrarIntentoFallido(request.email());
            throw e;
        }
        Usuario usuario = usuarioRepository.findByEmailAndDeletedAtIsNull(request.email())
                .orElseThrow(() -> new IllegalStateException("Credenciales invalidas"));
        // Con una ventana de mantenimiento en curso solo entra el SUPER_ADMIN (503 para el resto).
        ventanaMantenimientoService.validarPuedeOperar(usuario);
        if (usuario.getBloqueadoHasta() != null || (usuario.getIntentosFallidos() != null && usuario.getIntentosFallidos() > 0)) {
            usuario.setIntentosFallidos(0);
            usuario.setBloqueadoHasta(null);
            usuarioRepository.save(usuario);
        }
        String accessToken = jwtTokenProvider.generateAccessToken(usuario.getEmail());
        String refreshToken = createRefreshToken(usuario);
        return new LoginResult(new LoginResponse(accessToken, usuarioService.toDto(usuario)), refreshToken);
    }

    /** Suma un intento a la cuenta (si existe) y la bloquea al llegar al tope. Un correo que no es
     *  de nadie ya lo rechazó Spring con el mismo error genérico: no hay nada que contar. */
    private void registrarIntentoFallido(String email) {
        usuarioRepository.findByEmailAndDeletedAtIsNull(email).ifPresent(usuario -> {
            int intentos = (usuario.getIntentosFallidos() == null ? 0 : usuario.getIntentosFallidos()) + 1;
            usuario.setIntentosFallidos(intentos);
            if (intentos >= MAX_INTENTOS_FALLIDOS) {
                usuario.setBloqueadoHasta(LocalDateTime.now().plusMinutes(MINUTOS_BLOQUEO));
                usuario.setIntentosFallidos(0);
            }
            usuarioRepository.save(usuario);
        });
    }

    /** Borra refresh tokens y códigos de recuperación ya vencidos (ver TokenPurgeJob). */
    @Transactional
    public int purgarTokensVencidos() {
        LocalDateTime ahora = LocalDateTime.now();
        return refreshTokenRepository.deleteVencidos(ahora) + passwordResetTokenRepository.deleteVencidos(ahora);
    }

    private String createRefreshToken(Usuario usuario) {
        RefreshToken rt = new RefreshToken();
        rt.setUsuario(usuario);
        rt.setToken(PasswordGenerator.generateToken());
        rt.setExpiresAt(LocalDateTime.now().plusHours(refreshHours));
        refreshTokenRepository.save(rt);
        return rt.getToken();
    }

    @Transactional
    public LoginResponse refresh(String rawToken) {
        RefreshToken rt = refreshTokenRepository.findByTokenAndRevokedFalse(rawToken)
                .orElseThrow(() -> new IllegalStateException("Sesion expirada, inicia sesion de nuevo"));
        if (rt.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new IllegalStateException("Sesion expirada, inicia sesion de nuevo");
        }
        Usuario usuario = rt.getUsuario();
        // Una cuenta desactivada (o borrada) estando la sesion abierta tampoco puede renovar su
        // token: se bloquea aqui ademas de en JwtAuthFilter (defensa en profundidad).
        if (!usuario.isEnabled()) {
            throw new com.nexora.sport.exception.CuentaDesactivadaException("Tu cuenta fue desactivada. Contacta a tu administrador.");
        }
        // Sesiones abiertas antes de la ventana: tampoco se renuevan mientras este en curso.
        ventanaMantenimientoService.validarPuedeOperar(usuario);
        String accessToken = jwtTokenProvider.generateAccessToken(usuario.getEmail());
        return new LoginResponse(accessToken, usuarioService.toDto(usuario));
    }

    @Transactional
    public void logout(String rawToken) {
        refreshTokenRepository.findByTokenAndRevokedFalse(rawToken).ifPresent(rt -> {
            rt.setRevoked(true);
            refreshTokenRepository.save(rt);
        });
    }

    @Transactional
    public void forgotPassword(String email) {
        usuarioRepository.findByEmailAndDeletedAtIsNull(email).ifPresent(usuario -> {
            passwordResetTokenRepository.invalidateAllForUser(usuario.getId());
            PasswordResetToken token = new PasswordResetToken();
            token.setUsuario(usuario);
            token.setToken(PasswordGenerator.generateToken());
            token.setExpiresAt(LocalDateTime.now().plusMinutes(30));
            passwordResetTokenRepository.save(token);
            // Con acentos reales (a diferencia del resto de textos internos de la app):
            // un cuerpo sin ningun acento en español es lo bastante corto y ambiguo para
            // que el detector de idioma de Gmail lo confunda con ingles ("Parece que este
            // mensaje esta en ingles"), como le paso a un usuario real con este correo.
            String enlace = frontendUrl + "/reset-password?token=" + token.getToken();
            String cuerpo = "Recibimos una solicitud para restablecer tu contraseña en NexoraSport.\n\n" +
                    "Da clic en este enlace para continuar (válido 30 minutos):\n" + enlace + "\n\n" +
                    "Si el enlace no abre, entra a " + frontendUrl + "/reset-password y pega ahí este código:\n" +
                    token.getToken() + "\n\n" +
                    "Si tú no solicitaste este cambio, ignora este correo; tu contraseña sigue igual.";
            // Mismo diseño de marca que el resto de correos, con el color del centro del usuario.
            CorreoPlantilla.Marca marca = CorreoPlantilla.Marca.de(usuario.getCentro(), frontendUrl);
            String html = CorreoPlantilla.documento(marca, "Recupera tu contraseña",
                    "Restablece tu contraseña en NexoraSport. El enlace vence en 30 minutos.",
                    CorreoPlantilla.parrafo("Recibimos una solicitud para restablecer tu contraseña.")
                    + CorreoPlantilla.parrafo("Da clic en el botón para continuar. El enlace vence en <b>30 minutos</b>.")
                    + CorreoPlantilla.boton(marca, "Restablecer contraseña", enlace)
                    + CorreoPlantilla.cajaDato(marca, "O pega este código en la pantalla de recuperación",
                        "<span style=\"font-family:Consolas,'Courier New',monospace;font-size:18px;font-weight:700;letter-spacing:2px;color:#0f172a;\">"
                        + CorreoPlantilla.esc(token.getToken()) + "</span>")
                    + CorreoPlantilla.aviso("Si tú no solicitaste este cambio, ignora este correo; tu contraseña sigue igual."));
            mailService.enviarHtml(MailService.Remitente.de(usuario.getCentro()), usuario.getEmail(),
                    "Recupera tu contraseña - NexoraSport", cuerpo, html);
        });
        // Respuesta generica sin importar si el correo existe, para no filtrar informacion.
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        PasswordResetToken token = passwordResetTokenRepository.findByTokenAndUsedFalse(rawToken)
                .orElseThrow(() -> new IllegalArgumentException("Codigo invalido o expirado"));
        if (token.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("Codigo invalido o expirado");
        }
        Usuario usuario = token.getUsuario();
        usuario.setPasswordHash(passwordEncoder.encode(newPassword));
        usuario.setMustChangePassword(false);
        // Quien recuperó su contraseña por correo ya probó que es el dueño: se desbloquea.
        usuario.setIntentosFallidos(0);
        usuario.setBloqueadoHasta(null);
        usuarioRepository.save(usuario);
        token.setUsed(true);
        passwordResetTokenRepository.save(token);
        refreshTokenRepository.revokeAllForUser(usuario.getId());
    }

    @Transactional
    public void changePassword(Usuario usuario, String currentPassword, String newPassword) {
        // En el primer login se pide la contraseña temporal para confirmar que es el dueño
        // quien la cambia (no alguien que dejó la sesión abierta).
        if (!passwordEncoder.matches(currentPassword, usuario.getPasswordHash())) {
            throw new IllegalArgumentException("La contraseña temporal no es correcta");
        }
        if (passwordEncoder.matches(newPassword, usuario.getPasswordHash())) {
            throw new IllegalArgumentException("La nueva contraseña debe ser distinta de la temporal");
        }
        usuario.setPasswordHash(passwordEncoder.encode(newPassword));
        usuario.setMustChangePassword(false);
        usuarioRepository.save(usuario);
        refreshTokenRepository.revokeAllForUser(usuario.getId());
    }

    /** Salida de la pantalla obligatoria del primer login: una vez aceptados no se vuelven a pedir. */
    @Transactional
    public void aceptarTerminos(Usuario usuario) {
        LocalDateTime ahora = LocalDateTime.now();
        usuario.setTerminosAceptadosEn(ahora);
        usuario.setAvisoPrivacidadAceptadoEn(ahora);
        usuarioRepository.save(usuario);
    }
}
