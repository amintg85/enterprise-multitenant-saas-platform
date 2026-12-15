package com.nimbus.saas.web;

import com.nimbus.saas.domain.Role;
import com.nimbus.saas.service.InvitationService;
import com.nimbus.saas.service.OrganizationService;
import com.nimbus.saas.service.Params;
import com.nimbus.saas.web.dto.OrgDtos.ChangeRoleRequest;
import com.nimbus.saas.web.dto.OrgDtos.DeleteOrganizationRequest;
import com.nimbus.saas.web.dto.OrgDtos.InvitationCreated;
import com.nimbus.saas.web.dto.OrgDtos.InvitationView;
import com.nimbus.saas.web.dto.OrgDtos.InviteRequest;
import com.nimbus.saas.web.dto.OrgDtos.MemberView;
import com.nimbus.saas.web.dto.OrgDtos.OrganizationDetail;
import com.nimbus.saas.web.dto.OrgDtos.UpdateOrganizationRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Organization & team")
@SecurityRequirement(name = "bearer")
public class OrganizationController {
    private final OrganizationService organizations;
    private final InvitationService invitations;

    public OrganizationController(OrganizationService organizations, InvitationService invitations) {
        this.organizations = organizations;
        this.invitations = invitations;
    }

    @GetMapping("/api/organization")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public OrganizationDetail get() {
        return organizations.get();
    }

    @PutMapping("/api/organization")
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public OrganizationDetail update(@Valid @RequestBody UpdateOrganizationRequest body) {
        return organizations.update(body);
    }

    @DeleteMapping("/api/organization")
    @PreAuthorize("hasAuthority('ORG_DELETE')")
    @Operation(summary = "Delete the organization and all its data (owner only; type the name to confirm)")
    public ResponseEntity<Void> delete(@Valid @RequestBody DeleteOrganizationRequest body) {
        organizations.delete(body.confirmName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/team/members")
    @PreAuthorize("hasAuthority('MEMBERS_READ')")
    public List<MemberView> members() {
        return organizations.members();
    }

    @PatchMapping("/api/team/members/{id}")
    @PreAuthorize("hasAuthority('MEMBERS_MANAGE')")
    public MemberView changeRole(@PathVariable UUID id, @Valid @RequestBody ChangeRoleRequest body) {
        return organizations.changeRole(id, Params.parse(Role.class, body.role(), "role"));
    }

    @DeleteMapping("/api/team/members/{id}")
    @PreAuthorize("hasAuthority('MEMBERS_MANAGE')")
    public ResponseEntity<Void> remove(@PathVariable UUID id) {
        organizations.remove(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/team/leave")
    @PreAuthorize("hasAuthority('ORG_READ')")
    @Operation(summary = "Leave the current organization")
    public ResponseEntity<Void> leave() {
        organizations.leave();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/team/invitations")
    @PreAuthorize("hasAuthority('MEMBERS_MANAGE')")
    public List<InvitationView> pendingInvitations() {
        return invitations.pending();
    }

    @PostMapping("/api/team/invitations")
    @PreAuthorize("hasAuthority('MEMBERS_MANAGE')")
    @Operation(summary = "Invite someone by email; the accept link is returned once")
    public ResponseEntity<InvitationCreated> invite(@Valid @RequestBody InviteRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(invitations.invite(body.email(), Params.parse(Role.class, body.role(), "role")));
    }

    @PostMapping("/api/team/invitations/{id}/resend")
    @PreAuthorize("hasAuthority('MEMBERS_MANAGE')")
    public InvitationCreated resend(@PathVariable UUID id) {
        return invitations.resend(id);
    }

    @DeleteMapping("/api/team/invitations/{id}")
    @PreAuthorize("hasAuthority('MEMBERS_MANAGE')")
    public ResponseEntity<Void> revoke(@PathVariable UUID id) {
        invitations.revoke(id);
        return ResponseEntity.noContent().build();
    }
}
