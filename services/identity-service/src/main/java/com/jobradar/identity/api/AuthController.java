package com.jobradar.identity.api;

import com.jobradar.identity.api.dto.LoginRequest;
import com.jobradar.identity.api.dto.RefreshRequest;
import com.jobradar.identity.api.dto.RegisterRequest;
import com.jobradar.identity.api.dto.TokenResponse;
import com.jobradar.identity.application.AuthService;
import com.jobradar.identity.application.RegisterCommand;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public authentication endpoints (reached as {@code /api/auth/**} through the gateway). */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    public ResponseEntity<TokenResponse> register(@Valid @RequestBody RegisterRequest request) {
        var tokens = auth.register(new RegisterCommand(request.inviteCode(), request.email(), request.password(),
                request.displayName()));
        return noStore(HttpStatus.CREATED, TokenResponse.from(tokens));
    }

    /**
     * The client IP comes from {@code getRemoteAddr()}: with {@code server.forward-headers-strategy=native}
     * Tomcat takes it from {@code X-Forwarded-For} only when the direct peer is a trusted internal proxy
     * (the gateway), so a client cannot spoof it.
     */
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        var tokens = auth.login(request.email(), request.password(), http.getRemoteAddr());
        return noStore(HttpStatus.OK, TokenResponse.from(tokens));
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        return noStore(HttpStatus.OK, TokenResponse.from(auth.refresh(request.refreshToken())));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshRequest request) {
        auth.logout(request.refreshToken());
    }

    /** Token responses must never be cached by a proxy or the browser (RFC 6749 section 5.1). */
    private static ResponseEntity<TokenResponse> noStore(HttpStatus status, TokenResponse body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }
}
