package com.mosque.crm.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mosque.crm.entity.Organization;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.service.MemberGuideService;

/**
 * Public download of the member guide PDF, so an organization can link to it from a welcome
 * message, a website or a QR code. The document contains no personal data: the organization
 * name and its contact details are the only variables.
 */
@RestController
@RequestMapping("/public/manuals")
public class MemberGuideController {

    private final MemberGuideService memberGuideService;
    private final OrganizationRepository organizationRepository;

    public MemberGuideController(MemberGuideService memberGuideService,
                                 OrganizationRepository organizationRepository) {
        this.memberGuideService = memberGuideService;
        this.organizationRepository = organizationRepository;
    }

    @GetMapping("/member-guide")
    public ResponseEntity<byte[]> memberGuide(
            @RequestParam(name = "lang", required = false) String language,
            @RequestParam(name = "handle", required = false) String handle) {

        Organization organization = null;
        if (handle != null && !handle.isBlank()) {
            organization = organizationRepository.findByHandle(handle.trim()).orElse(null);
        }

        byte[] pdf = memberGuideService.renderPdf(language, organization);
        if (pdf == null || pdf.length == 0) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + memberGuideService.filename(language) + "\"")
                .cacheControl(CacheControl.noCache())
                .body(pdf);
    }
}
