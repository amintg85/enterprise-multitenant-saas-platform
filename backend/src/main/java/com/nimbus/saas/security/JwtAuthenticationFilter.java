package com.nimbus.saas.security;

import tools.jackson.databind.ObjectMapper;
import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.domain.Enums.OrgStatus;
import com.nimbus.saas.domain.Membership;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.User;
import com.nimbus.saas.repo.MembershipRepository;
import com.nimbus.saas.repo.OrganizationRepository;
import com.nimbus.saas.repo.UserRepository;
import com.nimbus.saas.service.UsageService;
import com.nimbus.saas.tenancy.TenantContext;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates bearer tokens and establishes the tenant for the request.
 *
 * <p>The token only says who the user is and which organization they selected. Role, account status and
 * organization status are re-read from the database on every request, so removing a member, changing a
 * role, deactivating a user or suspending a tenant takes effect immediately rather than at token expiry.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    public static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";
    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final JwtService jwt;
    private final UserRepository users;
    private final MembershipRepository memberships;
    private final OrganizationRepository organizations;
    private final RateLimiter rateLimiter;
    private final UsageService usage;
    private final AppProperties props;
    private final ObjectMapper json;

    public JwtAuthenticationFilter(JwtService jwt, UserRepository users, MembershipRepository memberships,
            OrganizationRepository organizations, RateLimiter rateLimiter, UsageService usage, AppProperties props, ObjectMapper json) {
        this.jwt = jwt;
        this.users = users;
        this.memberships = memberships;
        this.organizations = organizations;
        this.rateLimiter = rateLimiter;
        this.usage = usage;
        this.props = props;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        String ip = request.getRemoteAddr();
        try {
            if (isCredentialEndpoint(path) && "POST".equals(request.getMethod())
                    && !rateLimiter.tryAcquire("auth:" + ip, props.rateLimit().loginPerMinute(), MINUTE)) {
                problem(response, HttpStatus.TOO_MANY_REQUESTS, "Too many attempts", "Please wait a minute and try again.");
                return;
            }
            String header = request.getHeader("Authorization");
            if (header == null || !header.startsWith("Bearer ")) {
                if (!rateLimiter.tryAcquire("anon:" + ip, props.rateLimit().apiPerMinute(), MINUTE)) {
                    problem(response, HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded", "Too many requests.");
                    return;
                }
                if (isRootScoped(path)) {
                    TenantContext.set(TenantContext.ROOT);
                }
                chain.doFilter(request, response);
                return;
            }

            JwtService.Claimset claims;
            try {
                claims = jwt.verify(header.substring(7).trim());
            } catch (JwtException | IllegalArgumentException e) {
                problem(response, HttpStatus.UNAUTHORIZED, "Invalid token", "The access token is invalid or has expired.");
                return;
            }
            Optional<User> user = users.findById(claims.userId()).filter(User::isActive);
            if (user.isEmpty()) {
                problem(response, HttpStatus.UNAUTHORIZED, "Invalid token", "This account is no longer active.");
                return;
            }
            if (!rateLimiter.tryAcquire("user:" + claims.userId(), props.rateLimit().apiPerMinute(), MINUTE)) {
                response.setHeader("Retry-After", "60");
                problem(response, HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded", "Too many requests; slow down.");
                return;
            }

            AuthenticatedUser principal;
            if (claims.organizationId() != null) {
                Optional<Membership> membership = memberships.findByOrganizationIdAndUserId(claims.organizationId(), claims.userId());
                if (membership.isEmpty()) {
                    problem(response, HttpStatus.UNAUTHORIZED, "Invalid token", "You are no longer a member of this organization.");
                    return;
                }
                Organization org = organizations.findById(claims.organizationId()).orElseThrow();
                if (org.getStatus() == OrgStatus.SUSPENDED && !path.startsWith("/api/auth/") && !path.startsWith("/api/admin/")) {
                    problem(response, HttpStatus.FORBIDDEN, "Organization suspended",
                            "This organization has been suspended by the platform administrator.");
                    return;
                }
                principal = new AuthenticatedUser(user.get().getId(), user.get().getEmail(), user.get().getFullName(), org.getId(),
                        membership.get().getRole(), user.get().isSuperAdmin());
                TenantContext.set(isRootScoped(path) ? TenantContext.ROOT : org.getId());
                // Account and billing recovery remain available after quota exhaustion.
                if (!path.startsWith("/api/auth/") && !path.startsWith("/api/account/")
                        && !path.startsWith("/api/billing") && !path.startsWith("/api/admin/") && !isRootScoped(path)) {
                    try {
                        usage.recordApiCall(org.getId());
                    } catch (com.nimbus.saas.service.ApiException e) {
                        problem(response, e.status(), e.title(), e.getMessage());
                        return;
                    }
                }
            } else {
                principal = new AuthenticatedUser(user.get().getId(), user.get().getEmail(), user.get().getFullName(), null, null,
                        user.get().isSuperAdmin());
                if (isRootScoped(path)) {
                    TenantContext.set(TenantContext.ROOT);
                }
            }

            List<GrantedAuthority> authorities = new ArrayList<>();
            if (principal.role() != null) {
                authorities.add(new SimpleGrantedAuthority("ROLE_" + principal.role().name()));
                principal.role().permissions().forEach(p -> authorities.add(new SimpleGrantedAuthority(p.name())));
            }
            if (principal.superAdmin()) {
                authorities.add(new SimpleGrantedAuthority(PLATFORM_ADMIN));
            }
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, authorities));
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
            SecurityContextHolder.clearContext();
        }
    }

    /**
     * Paths whose handlers legitimately act across tenants: the platform console (PLATFORM_ADMIN only, enforced by
     * SecurityConfig), sign-up (creates a new tenant), token-addressed invitations, and signed payment webhooks.
     * Their services filter by explicit ids. Every other request is pinned to the caller's organization.
     */
    static boolean isRootScoped(String path) {
        return path.startsWith("/api/admin/") || path.equals("/api/auth/register") || path.startsWith("/api/invitations/")
                || path.startsWith("/api/webhooks/");
    }

    private static boolean isCredentialEndpoint(String path) {
        // Endpoints that take a password. Refresh is excluded: it needs a 256-bit cookie token, and counting it here
        // would lock out users who simply reload the page; it falls under the general per-IP limit instead.
        return path.equals("/api/auth/login") || path.equals("/api/auth/register") || path.equals("/api/auth/password")
                || (path.startsWith("/api/invitations/") && path.endsWith("/accept"));
    }

    private void problem(HttpServletResponse response, HttpStatus status, String title, String detail) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", title);
        body.put("status", status.value());
        body.put("detail", detail);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), body);
    }
}
