package com.nimbus.saas.web;

import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.service.AuthService;
import com.nimbus.saas.service.InvitationService;
import com.nimbus.saas.web.dto.AuthDtos.SessionResponse;
import com.nimbus.saas.web.dto.OrgDtos.AcceptInvitationRequest;
import com.nimbus.saas.web.dto.OrgDtos.InvitationPreview;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Public, token-addressed invitation endpoints (the token is the capability). */
@RestController
@Tag(name = "Invitations (public)")
public class InvitationController {
    private final InvitationService invitations;
    private final AppProperties props;

    public InvitationController(InvitationService invitations, AppProperties props) {
        this.invitations = invitations;
        this.props = props;
    }

    @GetMapping("/api/invitations/{token}")
    @Operation(summary = "Preview an invitation")
    public InvitationPreview preview(@PathVariable String token) {
        return invitations.preview(token);
    }

    @PostMapping("/api/invitations/{token}/accept")
    @Operation(summary = "Accept: creates the account (new email) or verifies the existing account's password, then signs in")
    public ResponseEntity<SessionResponse> accept(@PathVariable String token, @Valid @RequestBody AcceptInvitationRequest body,
            HttpServletRequest request) {
        AuthService.Issued issued = invitations.accept(token, body, AuthController.client(request));
        ResponseCookie cookie = ResponseCookie.from(props.cookie().name(), issued.refreshToken()).httpOnly(true)
                .secure(props.cookie().secure()).sameSite("Strict").path("/api/auth").maxAge(props.jwt().refreshTtl()).build();
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(issued.session());
    }
}
