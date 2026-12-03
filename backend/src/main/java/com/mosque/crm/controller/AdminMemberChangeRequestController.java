package com.mosque.crm.controller;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mosque.crm.dto.FamilyLinkRequestDTO;
import com.mosque.crm.dto.JoinRequestReviewDTO;
import com.mosque.crm.dto.PersonChangeRequestDTO;
import com.mosque.crm.entity.User;
import com.mosque.crm.service.AuthorizationService;
import com.mosque.crm.service.FamilyLinkRequestService;
import com.mosque.crm.service.ProfileChangeRequestService;

/**
 * Admin endpoints for the two member-initiated change flows: profile edits and family link
 * requests. Access is guarded in code with {@code member_request.view} / {@code member_request.manage}.
 */
@RestController
@RequestMapping("/admin/member-change-requests")
public class AdminMemberChangeRequestController {

    private static final Logger log = LoggerFactory.getLogger(AdminMemberChangeRequestController.class);

    private final ProfileChangeRequestService profileChangeService;
    private final FamilyLinkRequestService familyLinkService;
    private final AuthorizationService authorizationService;

    public AdminMemberChangeRequestController(ProfileChangeRequestService profileChangeService,
                                              FamilyLinkRequestService familyLinkService,
                                              AuthorizationService authorizationService) {
        this.profileChangeService = profileChangeService;
        this.familyLinkService = familyLinkService;
        this.authorizationService = authorizationService;
    }

    // ==================== Profile changes ====================

    @GetMapping("/profile")
    public ResponseEntity<?> listProfileChanges(@RequestParam(required = false) String status) {
        if (!canView()) {
            return forbidden();
        }
        return ResponseEntity.ok(profileChangeService.getAll(status));
    }

    @GetMapping("/profile/{id}")
    public ResponseEntity<?> getProfileChange(@PathVariable Long id) {
        if (!canView()) {
            return forbidden();
        }
        try {
            return ResponseEntity.ok(profileChangeService.getById(id));
        } catch (IllegalArgumentException e) {
            return error(e, 404);
        }
    }

    @PutMapping("/profile/{id}/review")
    public ResponseEntity<?> reviewProfileChange(@PathVariable Long id, @RequestBody JoinRequestReviewDTO body) {
        if (!canManage()) {
            return forbidden();
        }
        try {
            String reviewer = currentUsername();
            if (isApprove(body)) {
                return ResponseEntity.ok(profileChangeService.approve(id, reviewer));
            }
            if (isReject(body)) {
                return ResponseEntity.ok(profileChangeService.reject(id, body.getRejectionReason(), reviewer));
            }
            return badRequest("action must be 'approve' or 'reject'");
        } catch (IllegalArgumentException e) {
            return error(e, 404);
        } catch (IllegalStateException e) {
            return error(e, 409);
        }
    }

    // ==================== Family requests ====================

    @GetMapping("/family")
    public ResponseEntity<?> listFamilyRequests(@RequestParam(required = false) String status) {
        if (!canView()) {
            return forbidden();
        }
        return ResponseEntity.ok(familyLinkService.getAll(status));
    }

    @GetMapping("/family/{id}")
    public ResponseEntity<?> getFamilyRequest(@PathVariable Long id) {
        if (!canView()) {
            return forbidden();
        }
        try {
            return ResponseEntity.ok(familyLinkService.getById(id));
        } catch (IllegalArgumentException e) {
            return error(e, 404);
        }
    }

    @PutMapping("/family/{id}/review")
    public ResponseEntity<?> reviewFamilyRequest(@PathVariable Long id, @RequestBody JoinRequestReviewDTO body) {
        if (!canManage()) {
            return forbidden();
        }
        try {
            String reviewer = currentUsername();
            if (isApprove(body)) {
                return ResponseEntity.ok(familyLinkService.approve(id, reviewer));
            }
            if (isReject(body)) {
                return ResponseEntity.ok(familyLinkService.reject(id, body.getRejectionReason(), reviewer));
            }
            return badRequest("action must be 'approve' or 'reject'");
        } catch (IllegalArgumentException e) {
            return error(e, 404);
        } catch (IllegalStateException e) {
            return error(e, 409);
        }
    }

    // ==================== Counts ====================

    @GetMapping("/pending-count")
    public ResponseEntity<?> pendingCount() {
        if (!canView()) {
            return forbidden();
        }
        long profile = profileChangeService.getPendingCount();
        long family = familyLinkService.getPendingCount();
        Map<String, Long> result = new HashMap<>();
        result.put("profilePending", profile);
        result.put("familyPending", family);
        result.put("total", profile + family);
        return ResponseEntity.ok(result);
    }

    // ==================== Helpers ====================

    private boolean canView() {
        return authorizationService.hasPermission("member_request.view")
                || authorizationService.hasPermission("member_request.manage");
    }

    private boolean canManage() {
        return authorizationService.hasPermission("member_request.manage");
    }

    private boolean isApprove(JoinRequestReviewDTO body) {
        return body != null && body.getAction() != null && "approve".equalsIgnoreCase(body.getAction().trim());
    }

    private boolean isReject(JoinRequestReviewDTO body) {
        return body != null && body.getAction() != null && "reject".equalsIgnoreCase(body.getAction().trim());
    }

    private String currentUsername() {
        User user = authorizationService.getCurrentUser();
        return user != null ? user.getUsername() : "system";
    }

    private ResponseEntity<Map<String, String>> forbidden() {
        Map<String, String> body = new HashMap<>();
        body.put("error", "You do not have permission to manage member change requests.");
        return ResponseEntity.status(403).body(body);
    }

    private ResponseEntity<Map<String, String>> badRequest(String message) {
        Map<String, String> body = new HashMap<>();
        body.put("error", message);
        return ResponseEntity.badRequest().body(body);
    }

    private ResponseEntity<Map<String, String>> error(RuntimeException e, int status) {
        log.warn("Member change request admin action failed: {}", e.getMessage());
        Map<String, String> body = new HashMap<>();
        body.put("error", e.getMessage());
        return ResponseEntity.status(status).body(body);
    }
}
