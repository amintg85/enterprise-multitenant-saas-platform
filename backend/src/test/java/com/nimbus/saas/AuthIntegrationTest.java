package com.nimbus.saas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

class AuthIntegrationTest extends IntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void registerCreatesOwnerSessionWithTrialAndHttpOnlyRefreshCookie() throws Exception {
        Session s = register("Acme Analytics");
        assertThat(s.token()).isNotBlank();
        assertThat(s.body().path("role").asString()).isEqualTo("OWNER");
        assertThat(s.body().path("organization").path("planCode").asString()).isEqualTo("STARTER");
        assertThat(s.body().path("organization").path("subscriptionStatus").asString()).isEqualTo("TRIALING");
        assertThat(s.refresh()).isNotNull();
        assertThat(s.refresh().isHttpOnly()).isTrue();
        assertThat(s.refresh().getPath()).isEqualTo("/api/auth");
        // The refresh token is never in the response body.
        assertThat(s.body().toString()).doesNotContain(s.refresh().getValue());
    }

    @Test
    void duplicateEmailAndWeakPasswordsAreRejected() throws Exception {
        Session s = register("Dup Co");
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body(Map.of("fullName", "X Y", "email",
                s.email(), "password", PASSWORD, "organizationName", "Other")))).andExpect(status().isConflict());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body(Map.of("fullName", "X Y", "email",
                unique("w") + "@example.test", "password", "abcdefghijklmn", "organizationName", "Weak"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("weak_password"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body(Map.of("fullName", "X Y", "email",
                "not-an-email", "password", PASSWORD, "organizationName", "Bad")))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists());
    }

    @Test
    void loginFailsGenericallyAndLocksAfterFiveFailures() throws Exception {
        Session s = register("Lockout Inc");
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("email", "nobody-" + unique("x") + "@example.test", "password", PASSWORD))))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.detail").value("Invalid email or password."));
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(body(Map.of("email", s.email(), "password", "Wrong-password-" + i)))).andExpect(status().isUnauthorized());
        }
        // Even the right password is refused while locked, with the same generic message.
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("email", s.email(), "password", PASSWORD))))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.detail").value("Invalid email or password."));
    }

    @Test
    void refreshRotatesTokensAndReuseRevokesTheWholeSessionFamily() throws Exception {
        Session s = register("Rotation Ltd");
        Cookie original = s.refresh();

        MvcResult first = mvc.perform(post("/api/auth/refresh").cookie(original).header("X-Requested-With", "fetch"))
                .andExpect(status().isOk()).andReturn();
        Cookie rotated = first.getResponse().getCookie("nimbus_rt");
        assertThat(rotated.getValue()).isNotEqualTo(original.getValue());

        // A replay right after rotation is a benign race (two tabs refreshing together) and is allowed...
        mvc.perform(post("/api/auth/refresh").cookie(original).header("X-Requested-With", "fetch")).andExpect(status().isOk());
        // ...but replaying it later is treated as theft...
        jdbc.update("update refresh_tokens set revoked_at = now() - interval '1 minute' where token_hash = ?",
                com.nimbus.saas.service.AuthService.sha256(original.getValue()));
        mvc.perform(post("/api/auth/refresh").cookie(original).header("X-Requested-With", "fetch"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("session_expired"));
        // ...which also kills the legitimately rotated token.
        mvc.perform(post("/api/auth/refresh").cookie(rotated).header("X-Requested-With", "fetch")).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshWithoutASessionCookieIsNotAnError() throws Exception {
        mvc.perform(post("/api/auth/refresh").header("X-Requested-With", "fetch")).andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/refresh")).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/refresh").cookie(new Cookie("nimbus_rt", "forged")).header("X-Requested-With", "fetch"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshAndLogoutRequireTheCsrfHeader() throws Exception {
        Session s = register("Csrf Co");
        mvc.perform(post("/api/auth/refresh").cookie(s.refresh())).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").cookie(s.refresh())).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").cookie(s.refresh()).header("X-Requested-With", "fetch")).andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/refresh").cookie(s.refresh()).header("X-Requested-With", "fetch")).andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpointsRejectMissingForgedAndTamperedTokens() throws Exception {
        Session s = register("Token Co");
        mvc.perform(get("/api/customers")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/customers").header("Authorization", "Bearer not-a-jwt")).andExpect(status().isUnauthorized());
        String[] parts = s.token().split("\\.");
        String tampered = parts[0] + "." + parts[1] + "x." + parts[2];
        mvc.perform(get("/api/customers").header("Authorization", "Bearer " + tampered)).andExpect(status().isUnauthorized());
        String noSignature = parts[0] + "." + parts[1] + ".";
        mvc.perform(get("/api/customers").header("Authorization", "Bearer " + noSignature)).andExpect(status().isUnauthorized());
        mvc.perform(s.auth(get("/api/auth/me"))).andExpect(status().isOk()).andExpect(jsonPath("$.user.email").value(s.email()))
                .andExpect(jsonPath("$.accessToken").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void changingPasswordKeepsThisSessionAndSignsOutOthers() throws Exception {
        Session s = register("Password Co");
        Session other = login(s.email(), PASSWORD);
        mvc.perform(s.auth(post("/api/auth/password")).cookie(s.refresh()).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("currentPassword", "wrong-password-1", "newPassword", "Another-strong-99"))))
                .andExpect(status().isBadRequest());
        mvc.perform(s.auth(post("/api/auth/password")).cookie(s.refresh()).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("currentPassword", PASSWORD, "newPassword", "Another-strong-99")))).andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/refresh").cookie(other.refresh()).header("X-Requested-With", "fetch")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").cookie(s.refresh()).header("X-Requested-With", "fetch")).andExpect(status().isOk());
        login(s.email(), "Another-strong-99");
    }

    @Test
    void securityHeadersAreSet() throws Exception {
        mvc.perform(get("/api/plans")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Frame-Options", "DENY"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().exists("Content-Security-Policy"))
                .andExpect(jsonPath("$.length()").value(3));
    }
}
