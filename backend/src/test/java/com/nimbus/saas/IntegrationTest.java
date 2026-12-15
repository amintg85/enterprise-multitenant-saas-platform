package com.nimbus.saas;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Base for integration tests: the full application against real PostgreSQL and Redis (Testcontainers), driven
 * through MockMvc with the complete security filter chain. Containers are started once per JVM and shared.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTest {
    public static final String PASSWORD = "Correct-horse-42!";

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    /** A signed-in user: access token, refresh cookie and ids from the session response. */
    public record Session(String token, Cookie refresh, UUID userId, UUID orgId, String email, JsonNode body) {
        public MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request) {
            return request.header("Authorization", "Bearer " + token);
        }
    }

    protected static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** Registers a new user with a new organization (the user is its OWNER). */
    protected Session register(String orgName) throws Exception {
        String email = unique("owner").toLowerCase() + "@example.test";
        MvcResult result = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("fullName", "Owner " + orgName, "email", email, "password", PASSWORD,
                        "organizationName", orgName))))
                .andReturn();
        if (result.getResponse().getStatus() != 201) {
            throw new AssertionError("register failed: " + result.getResponse().getContentAsString());
        }
        return session(result, email);
    }

    protected Session login(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password)))).andReturn();
        if (result.getResponse().getStatus() != 200) {
            throw new AssertionError("login failed: " + result.getResponse().getContentAsString());
        }
        return session(result, email);
    }

    protected Session session(MvcResult result, String email) throws Exception {
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        JsonNode org = body.path("organization");
        return new Session(body.path("accessToken").asString(), result.getResponse().getCookie("nimbus_rt"),
                UUID.fromString(body.path("user").path("id").asString()), org.isNull() || org.isMissingNode() ? null : UUID.fromString(org.path("id").asString()),
                email, body);
    }

    /** Invites {@code email} into the owner's organization with {@code role} and accepts as a new account. */
    protected Session addMember(Session owner, String role) throws Exception {
        String email = unique(role.toLowerCase()).toLowerCase() + "@example.test";
        JsonNode created = readJson(mvc.perform(owner.auth(post("/api/team/invitations")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "role", role)))).andReturn());
        String url = created.path("acceptUrl").asString();
        String token = url.substring(url.lastIndexOf('/') + 1);
        MvcResult accepted = mvc.perform(post("/api/invitations/" + token + "/accept").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("fullName", "Test " + role, "password", PASSWORD)))).andReturn();
        if (accepted.getResponse().getStatus() != 200) {
            throw new AssertionError("accept failed: " + accepted.getResponse().getContentAsString());
        }
        return session(accepted, email);
    }

    protected JsonNode createCustomer(Session s, String name) throws Exception {
        return readJson(mvc.perform(s.auth(post("/api/customers")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", name, "email", unique("c").toLowerCase() + "@customer.test", "company", "Acme",
                        "country", "US", "status", "ACTIVE")))).andReturn());
    }

    protected JsonNode getJson(Session s, String path) throws Exception {
        return readJson(mvc.perform(s.auth(get(path))).andReturn());
    }

    protected JsonNode readJson(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        return body.isEmpty() ? json.nullNode() : json.readTree(body);
    }

    protected String body(Object value) throws Exception {
        return json.writeValueAsString(value);
    }
}
