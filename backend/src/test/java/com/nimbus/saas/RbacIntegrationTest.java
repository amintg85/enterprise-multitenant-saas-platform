package com.nimbus.saas;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class RbacIntegrationTest extends IntegrationTest {

    @Test
    void viewerIsReadOnly() throws Exception {
        Session owner = register(unique("Viewer Org"));
        Session viewer = addMember(owner, "VIEWER");
        mvc.perform(viewer.auth(get("/api/customers"))).andExpect(status().isOk());
        mvc.perform(viewer.auth(get("/api/analytics/overview"))).andExpect(status().isOk());
        mvc.perform(viewer.auth(post("/api/customers")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("name", "N", "email", "n@n.test", "status", "ACTIVE")))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));
        mvc.perform(viewer.auth(get("/api/audit"))).andExpect(status().isForbidden());
        mvc.perform(viewer.auth(get("/api/billing"))).andExpect(status().isForbidden());
        mvc.perform(viewer.auth(get("/api/team/invitations"))).andExpect(status().isForbidden());
        mvc.perform(viewer.auth(put("/api/organization")).contentType(MediaType.APPLICATION_JSON).content(body(Map.of("name", "X Org"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void memberWritesBusinessDataButCannotManageTeamOrBilling() throws Exception {
        Session owner = register(unique("Member Org"));
        Session member = addMember(owner, "MEMBER");
        createCustomer(member, "Created By Member");
        mvc.perform(member.auth(post("/api/team/invitations")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("email", "x@example.test", "role", "VIEWER")))).andExpect(status().isForbidden());
        mvc.perform(member.auth(post("/api/billing/checkout")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("planCode", "GROWTH")))).andExpect(status().isForbidden());
    }

    @Test
    void adminManagesTeamButNotBillingOrDeletionAndCannotCreateOwners() throws Exception {
        Session owner = register(unique("Admin Org"));
        Session admin = addMember(owner, "ADMIN");
        mvc.perform(admin.auth(get("/api/billing"))).andExpect(status().isOk());
        mvc.perform(admin.auth(post("/api/billing/checkout")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("planCode", "GROWTH")))).andExpect(status().isForbidden());
        mvc.perform(admin.auth(delete("/api/organization")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("confirmName", "x")))).andExpect(status().isForbidden());

        JsonNode members = getJson(owner, "/api/team/members");
        String ownerMembership = members.get(0).path("id").asString();
        String adminMembership = members.get(1).path("id").asString();
        // An admin can neither demote the owner nor promote anyone to owner.
        mvc.perform(admin.auth(patch("/api/team/members/" + ownerMembership)).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("role", "VIEWER")))).andExpect(status().isForbidden());
        mvc.perform(admin.auth(patch("/api/team/members/" + adminMembership)).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("role", "OWNER")))).andExpect(status().isForbidden());
        mvc.perform(admin.auth(post("/api/team/invitations")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("email", unique("o") + "@example.test", "role", "OWNER")))).andExpect(status().isBadRequest());
    }

    @Test
    void roleChangesTakeEffectImmediatelyWithoutWaitingForTokenExpiry() throws Exception {
        Session owner = register(unique("Live Roles"));
        Session member = addMember(owner, "MEMBER");
        createCustomer(member, "Before Demotion");
        String memberMembership = getJson(owner, "/api/team/members").get(1).path("id").asString();
        mvc.perform(owner.auth(patch("/api/team/members/" + memberMembership)).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("role", "VIEWER")))).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("VIEWER"));
        // Same (still unexpired) access token, new permissions.
        mvc.perform(member.auth(post("/api/customers")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("name", "N", "email", "n2@n.test", "status", "ACTIVE")))).andExpect(status().isForbidden());

        mvc.perform(owner.auth(delete("/api/team/members/" + memberMembership))).andExpect(status().isNoContent());
        mvc.perform(member.auth(get("/api/customers"))).andExpect(status().isUnauthorized());
    }

    @Test
    void theLastOwnerCannotBeDemotedOrLeave() throws Exception {
        Session owner = register(unique("Last Owner"));
        String ownerMembership = getJson(owner, "/api/team/members").get(0).path("id").asString();
        mvc.perform(owner.auth(patch("/api/team/members/" + ownerMembership)).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("role", "ADMIN")))).andExpect(status().isConflict());
        mvc.perform(owner.auth(post("/api/team/leave"))).andExpect(status().isConflict());
    }

    @Test
    void platformConsoleIsSuperAdminOnly() throws Exception {
        Session owner = register(unique("Not Admin"));
        mvc.perform(owner.auth(get("/api/admin/overview"))).andExpect(status().isForbidden());
        mvc.perform(owner.auth(get("/api/admin/tenants"))).andExpect(status().isForbidden());
        mvc.perform(owner.auth(post("/api/admin/tenants/" + owner.orgId() + "/suspend"))).andExpect(status().isForbidden());
    }

    @Test
    void seatLimitOfThePlanIsEnforcedWith402() throws Exception {
        Session owner = register(unique("Seats"));
        // Starter: 3 seats = owner + 2 (members or pending invitations).
        for (int i = 0; i < 2; i++) {
            mvc.perform(owner.auth(post("/api/team/invitations")).contentType(MediaType.APPLICATION_JSON)
                    .content(body(Map.of("email", unique("s") + "@example.test", "role", "MEMBER")))).andExpect(status().isCreated());
        }
        mvc.perform(owner.auth(post("/api/team/invitations")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("email", unique("s") + "@example.test", "role", "MEMBER")))).andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("plan_limit"));
    }

    @Test
    void deletingAnOrganizationRequiresTheExactNameAndRemovesAccess() throws Exception {
        String name = unique("Doomed");
        Session owner = register(name);
        mvc.perform(owner.auth(delete("/api/organization")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("confirmName", "wrong")))).andExpect(status().isBadRequest());
        mvc.perform(owner.auth(delete("/api/organization")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("confirmName", name)))).andExpect(status().isNoContent());
        mvc.perform(owner.auth(get("/api/customers"))).andExpect(status().isUnauthorized());
    }
}
