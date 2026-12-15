package com.nimbus.saas.web;

import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.security.AuthenticatedUser;
import com.nimbus.saas.security.CurrentUser;
import com.nimbus.saas.service.ApiException;
import com.nimbus.saas.service.AuthService;
import com.nimbus.saas.web.dto.AuthDtos.ChangePasswordRequest;
import com.nimbus.saas.web.dto.AuthDtos.LoginRequest;
import com.nimbus.saas.web.dto.AuthDtos.RegisterRequest;
import com.nimbus.saas.web.dto.AuthDtos.SessionResponse;
import com.nimbus.saas.web.dto.AuthDtos.SwitchRequest;
import com.nimbus.saas.web.dto.AuthDtos.UpdateProfileRequest;
import com.nimbus.saas.web.dto.AuthDtos.UserView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sessions. The access token is returned in the body (the SPA keeps it in memory only); the refresh token
 * is set as an HttpOnly, SameSite=Strict cookie scoped to /api/auth, so page scripts can never read it.
 * Cookie-authenticated endpoints (refresh, logout) also require {@code X-Requested-With}, which a cross-site
 * form cannot send, as a second CSRF defence on top of SameSite.
 */
@RestController
@Tag(name = "Authentication")
public class AuthController {
    static final String CSRF_HEADER = "X-Requested-With";

    private final AuthService auth;
    private final AppProperties props;

    public AuthController(AuthService auth, AppProperties props) {
        this.auth = auth;
        this.props = props;
    }

    @PostMapping("/api/auth/login")
    @Operation(summary = "Sign in with email and password")
    public ResponseEntity<SessionResponse> login(@Valid @RequestBody LoginRequest body, HttpServletRequest request) {
        return withCookie(auth.login(body.email(), body.password(), client(request)));
    }

    @PostMapping("/api/auth/register")
    @Operation(summary = "Create an account and a new organization (14-day Starter trial)")
    public ResponseEntity<SessionResponse> register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request) {
        AuthService.Issued issued = auth.register(body, client(request));
        return ResponseEntity.status(HttpStatus.CREATED).header(HttpHeaders.SET_COOKIE, cookie(issued.refreshToken()).toString())
                .body(issued.session());
    }

    @PostMapping("/api/auth/refresh")
    @Operation(summary = "Rotate the refresh cookie and get a new access token (204 when the browser has no session)")
    public ResponseEntity<SessionResponse> refresh(HttpServletRequest request, HttpServletResponse response) {
        requireCsrfHeader(request);
        // The SPA asks on every first load; a visitor who never signed in is not an error.
        if (refreshCookie(request) == null) return ResponseEntity.noContent().build();
        try {
            return withCookie(auth.refresh(refreshCookie(request), client(request)));
        } catch (ApiException e) {
            response.addHeader(HttpHeaders.SET_COOKIE, clearCookie().toString());
            throw e;
        }
    }

    @PostMapping("/api/auth/logout")
    @Operation(summary = "Revoke this session")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        requireCsrfHeader(request);
        auth.logout(refreshCookie(request));
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, clearCookie().toString()).build();
    }

    @GetMapping("/api/auth/me")
    @Operation(summary = "The signed-in user, current organization, role and permissions")
    @SecurityRequirement(name = "bearer")
    public SessionResponse me() {
        AuthenticatedUser me = CurrentUser.get();
        return auth.describe(me.userId(), me.organizationId());
    }

    @PostMapping("/api/auth/switch")
    @Operation(summary = "Switch to another organization you belong to")
    @SecurityRequirement(name = "bearer")
    public ResponseEntity<SessionResponse> switchOrganization(@Valid @RequestBody SwitchRequest body, HttpServletRequest request) {
        return withCookie(auth.switchOrganization(CurrentUser.get().userId(), body.organizationId(), refreshCookie(request), client(request)));
    }

    @PutMapping("/api/account/profile")
    @Operation(summary = "Update your name")
    @SecurityRequirement(name = "bearer")
    public UserView updateProfile(@Valid @RequestBody UpdateProfileRequest body) {
        return auth.updateProfile(CurrentUser.get().userId(), body.fullName());
    }

    @PostMapping("/api/auth/password")
    @Operation(summary = "Change your password (signs out your other sessions)")
    @SecurityRequirement(name = "bearer")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest body, HttpServletRequest request) {
        auth.changePassword(CurrentUser.get().userId(), body.currentPassword(), body.newPassword(), refreshCookie(request));
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------------ helpers

    static AuthService.ClientInfo client(HttpServletRequest request) {
        return new AuthService.ClientInfo(request.getRemoteAddr(), request.getHeader(HttpHeaders.USER_AGENT));
    }

    private ResponseEntity<SessionResponse> withCookie(AuthService.Issued issued) {
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie(issued.refreshToken()).toString()).body(issued.session());
    }

    /** The refresh cookie is path-scoped to /api/auth, so it is only sent there; elsewhere this returns null. */
    private String refreshCookie(HttpServletRequest request) {
        if (request.getCookies() == null) return null;
        for (var c : request.getCookies()) {
            if (c.getName().equals(props.cookie().name())) return c.getValue();
        }
        return null;
    }

    private ResponseCookie cookie(String value) {
        return ResponseCookie.from(props.cookie().name(), value).httpOnly(true).secure(props.cookie().secure()).sameSite("Strict")
                .path("/api/auth").maxAge(props.jwt().refreshTtl()).build();
    }

    private ResponseCookie clearCookie() {
        return ResponseCookie.from(props.cookie().name(), "").httpOnly(true).secure(props.cookie().secure()).sameSite("Strict")
                .path("/api/auth").maxAge(0).build();
    }

    private static void requireCsrfHeader(HttpServletRequest request) {
        if (request.getHeader(CSRF_HEADER) == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Missing header", "This endpoint requires the X-Requested-With header.", "csrf");
        }
    }
}
