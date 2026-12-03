package com.mosque.crm.controller;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mosque.crm.dto.FamilyLinkRequestCreateDTO;
import com.mosque.crm.dto.FamilyLinkRequestDTO;
import com.mosque.crm.dto.PersonChangeRequestCreateDTO;
import com.mosque.crm.dto.PersonChangeRequestDTO;
import com.mosque.crm.service.FamilyLinkRequestService;
import com.mosque.crm.service.ProfileChangeRequestService;
import com.mosque.crm.subscription.PlanFeatureRequired;

import jakarta.validation.Valid;

/**
 * Member self-service endpoints: submit profile edits and family link requests, and follow their
 * approval status. Requires a logged-in user whose account is linked to a member profile.
 */
@RestController
@RequestMapping("/member/change-requests")
@PlanFeatureRequired("member.portal")
public class MemberChangeRequestController {

    private static final Logger log = LoggerFactory.getLogger(MemberChangeRequestController.class);

    private final ProfileChangeRequestService profileChangeService;
    private final FamilyLinkRequestService familyLinkService;

    public MemberChangeRequestController(ProfileChangeRequestService profileChangeService,
                                         FamilyLinkRequestService familyLinkService) {
        this.profileChangeService = profileChangeService;
        this.familyLinkService = familyLinkService;
    }

    @GetMapping("/profile")
    public ResponseEntity<?> myProfileChanges() {
        try {
            List<PersonChangeRequestDTO> result = profileChangeService.getMyRequests();
            return ResponseEntity.ok(result);
        } catch (IllegalStateException e) {
            return error(e, 400);
        }
    }

    @PostMapping("/profile")
    public ResponseEntity<?> submitProfileChange(@Valid @RequestBody PersonChangeRequestCreateDTO dto) {
        try {
            return ResponseEntity.ok(profileChangeService.create(dto));
        } catch (IllegalArgumentException e) {
            return error(e, 400);
        } catch (IllegalStateException e) {
            return error(e, 409);
        }
    }

    @GetMapping("/family")
    public ResponseEntity<?> myFamilyRequests() {
        try {
            List<FamilyLinkRequestDTO> result = familyLinkService.getMyRequests();
            return ResponseEntity.ok(result);
        } catch (IllegalStateException e) {
            return error(e, 400);
        }
    }

    @PostMapping("/family")
    public ResponseEntity<?> submitFamilyRequest(@Valid @RequestBody FamilyLinkRequestCreateDTO dto) {
        try {
            return ResponseEntity.ok(familyLinkService.create(dto));
        } catch (IllegalArgumentException e) {
            return error(e, 400);
        } catch (IllegalStateException e) {
            return error(e, 409);
        }
    }

    /**
     * Update one of the member's pending family requests. When the request was already reviewed
     * in the meantime, the service stores the edit as a new request instead.
     */
    @PutMapping("/family/{id}")
    public ResponseEntity<?> updateFamilyRequest(@PathVariable Long id,
                                                 @Valid @RequestBody FamilyLinkRequestCreateDTO dto) {
        try {
            return ResponseEntity.ok(familyLinkService.update(id, dto));
        } catch (IllegalArgumentException e) {
            return error(e, 400);
        } catch (IllegalStateException e) {
            return error(e, 409);
        }
    }

    private ResponseEntity<Map<String, String>> error(RuntimeException e, int status) {
        log.warn("Member change request failed: {}", e.getMessage());
        Map<String, String> body = new HashMap<>();
        body.put("error", e.getMessage());
        return ResponseEntity.status(status).body(body);
    }
}
