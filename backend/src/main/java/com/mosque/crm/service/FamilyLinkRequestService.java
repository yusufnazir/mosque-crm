package com.mosque.crm.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mosque.crm.dto.FamilyLinkRequestCreateDTO;
import com.mosque.crm.dto.FamilyLinkRequestDTO;
import com.mosque.crm.entity.FamilyLinkRequest;
import com.mosque.crm.entity.Person;
import com.mosque.crm.entity.User;
import com.mosque.crm.enums.PersonStatus;
import com.mosque.crm.repository.FamilyLinkRequestRepository;
import com.mosque.crm.repository.PersonRepository;

/**
 * Member requests to have another person added to their family, with tenant-admin approval.
 *
 * The request carries just the identity data the member knows. On creation (and on every read)
 * the service tries to match that data against existing members so the administrator can see
 * whether the person is already in the system before approving.
 */
@Service
@Transactional
public class FamilyLinkRequestService {

    private static final Logger log = LoggerFactory.getLogger(FamilyLinkRequestService.class);

    private final FamilyLinkRequestRepository repository;
    private final PersonRepository personRepository;
    private final RelationshipService relationshipService;
    private final AuthorizationService authorizationService;

    public FamilyLinkRequestService(FamilyLinkRequestRepository repository,
                                    PersonRepository personRepository,
                                    RelationshipService relationshipService,
                                    AuthorizationService authorizationService) {
        this.repository = repository;
        this.personRepository = personRepository;
        this.relationshipService = relationshipService;
        this.authorizationService = authorizationService;
    }

    // ==================== MEMBER ====================

    /**
     * Submit a new family request. A member may have several pending requests (e.g. two children);
     * to change one of them, use {@link #update(Long, FamilyLinkRequestCreateDTO)}.
     */
    public FamilyLinkRequestDTO create(FamilyLinkRequestCreateDTO dto) {
        Person requester = resolveCurrentPerson();

        FamilyLinkRequest request = new FamilyLinkRequest();
        request.setOrganizationId(requester.getOrganizationId());
        request.setRequesterPersonId(requester.getId());
        request.setStatus(FamilyLinkRequest.Status.PENDING.name());
        applySubmittedValues(request, dto);

        FamilyLinkRequest saved = repository.save(request);
        log.info("Member {} submitted family link request {}", requester.getId(), saved.getId());
        return toDTO(saved);
    }

    /**
     * Replace the values of an existing pending request.
     *
     * When the administrator approved or rejected the request while the member was editing it,
     * the edit is stored as a NEW request so the member's changes are never silently lost.
     */
    public FamilyLinkRequestDTO update(Long id, FamilyLinkRequestCreateDTO dto) {
        Person requester = resolveCurrentPerson();
        FamilyLinkRequest request = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Family request not found: " + id));
        if (!request.getRequesterPersonId().equals(requester.getId())) {
            throw new IllegalArgumentException("Family request not found: " + id);
        }
        if (!FamilyLinkRequest.Status.PENDING.name().equals(request.getStatus())) {
            log.info("Family link request {} was already {} — creating a new request for the member's edit",
                    id, request.getStatus());
            return create(dto);
        }

        applySubmittedValues(request, dto);
        FamilyLinkRequest saved = repository.save(request);
        log.info("Member {} updated family link request {}", requester.getId(), saved.getId());
        return toDTO(saved);
    }

    private void applySubmittedValues(FamilyLinkRequest request, FamilyLinkRequestCreateDTO dto) {
        request.setFirstName(trimToNull(dto.getFirstName()));
        request.setLastName(trimToNull(dto.getLastName()));
        request.setDateOfBirth(dto.getDateOfBirth());
        request.setIdNumber(trimToNull(dto.getIdNumber()));
        request.setGender(normalizeGender(dto.getGender()));
        request.setEmail(trimToNull(dto.getEmail()));
        request.setPhone(trimToNull(dto.getPhone()));
        request.setPhoneSecondary(trimToNull(dto.getPhoneSecondary()));
        request.setRelationshipType(normalizeRelationship(dto.getRelationshipType()));
        request.setMemberNote(trimToNull(dto.getMemberNote()));
        request.setSubmittedAt(LocalDateTime.now());

        Match match = resolveMatch(request.getOrganizationId(), request.getFirstName(), request.getLastName(),
                request.getDateOfBirth(), request.getIdNumber(), request.getRequesterPersonId());
        request.setMatchedPersonId(match.person != null ? match.person.getId() : null);
    }

    public List<FamilyLinkRequestDTO> getMyRequests() {
        Person requester = resolveCurrentPerson();
        return toDTOs(repository.findByRequesterPersonIdOrderBySubmittedAtDesc(requester.getId()));
    }

    // ==================== ADMIN ====================

    public List<FamilyLinkRequestDTO> getAll(String status) {
        List<FamilyLinkRequest> requests = status != null && !status.isBlank()
                ? repository.findByStatusOrderBySubmittedAtDesc(status)
                : repository.findAllByOrderBySubmittedAtDesc();
        return toDTOs(requests);
    }

    public FamilyLinkRequestDTO getById(Long id) {
        return toDTO(find(id));
    }

    public long getPendingCount() {
        return repository.countByStatus(FamilyLinkRequest.Status.PENDING.name());
    }

    /**
     * Link the requested person to the member's family.
     *
     * When an existing member matched, that record is linked; otherwise a new person is created
     * from the submitted details.
     */
    public FamilyLinkRequestDTO approve(Long id, String reviewedBy) {
        FamilyLinkRequest request = requirePending(id);
        Person requester = personRepository.findById(request.getRequesterPersonId())
                .orElseThrow(() -> new IllegalStateException("The member who requested this no longer exists."));

        Match match = resolveMatch(request.getOrganizationId(), request.getFirstName(), request.getLastName(),
                request.getDateOfBirth(), request.getIdNumber(), requester.getId());

        Person target = match.person;
        if (target == null && request.getMatchedPersonId() != null) {
            target = personRepository.findById(request.getMatchedPersonId()).orElse(null);
        }
        if (target == null) {
            target = createPerson(request);
        }
        if (target.getId().equals(requester.getId())) {
            throw new IllegalStateException("The requested person is the same as the member who submitted the request.");
        }

        request.setMatchedPersonId(target.getId());

        try {
            relationshipService.addRelationship(requester.getId(), target.getId(),
                    normalizeRelationship(request.getRelationshipType()));
        } catch (IllegalStateException e) {
            throw new IllegalStateException("This person could not be linked to your family: " + e.getMessage());
        }

        markReviewed(request, FamilyLinkRequest.Status.APPROVED, reviewedBy, null);
        FamilyLinkRequest saved = repository.save(request);
        log.info("Family link request {} approved by {} — linked person {} to member {}",
                saved.getId(), reviewedBy, target.getId(), requester.getId());
        return toDTO(saved);
    }

    public FamilyLinkRequestDTO reject(Long id, String rejectionReason, String reviewedBy) {
        FamilyLinkRequest request = requirePending(id);
        markReviewed(request, FamilyLinkRequest.Status.REJECTED, reviewedBy, trimToNull(rejectionReason));
        FamilyLinkRequest saved = repository.save(request);
        log.info("Family link request {} rejected by {}", saved.getId(), reviewedBy);
        return toDTO(saved);
    }

    // ==================== MATCHING ====================

    private Match resolveMatch(Long organizationId, String firstName, String lastName, LocalDate dateOfBirth,
                               String idNumber, Long excludePersonId) {
        if (idNumber != null && organizationId != null) {
            for (Person candidate : personRepository.findByOrganizationIdAndIdNumberIgnoreCase(organizationId, idNumber)) {
                if (!candidate.getId().equals(excludePersonId)) {
                    return new Match(candidate, FamilyLinkRequestDTO.MATCH_EXISTING, "ID_NUMBER");
                }
            }
        }

        if (firstName != null && lastName != null && organizationId != null) {
            List<Person> byName = personRepository.findByOrganizationIdAndFirstNameAndLastNameIgnoreCase(
                    organizationId, firstName, lastName);
            Person nameOnly = null;
            for (Person candidate : byName) {
                if (candidate.getId().equals(excludePersonId)) {
                    continue;
                }
                if (dateOfBirth != null && dateOfBirth.equals(candidate.getDateOfBirth())) {
                    return new Match(candidate, FamilyLinkRequestDTO.MATCH_EXISTING, "NAME_AND_DOB");
                }
                if (nameOnly == null) {
                    nameOnly = candidate;
                }
            }
            if (nameOnly != null) {
                return new Match(nameOnly, FamilyLinkRequestDTO.MATCH_POSSIBLE, "NAME_ONLY");
            }
        }

        return new Match(null, FamilyLinkRequestDTO.MATCH_NONE, null);
    }

    private Person createPerson(FamilyLinkRequest request) {
        Person person = new Person();
        person.setOrganizationId(request.getOrganizationId());
        person.setFirstName(request.getFirstName());
        person.setLastName(request.getLastName());
        person.setGender(request.getGender());
        person.setDateOfBirth(request.getDateOfBirth());
        person.setIdNumber(request.getIdNumber());
        person.setEmail(request.getEmail());
        person.setPhone(request.getPhone());
        person.setPhoneSecondary(request.getPhoneSecondary());
        person.setStatus(PersonStatus.ACTIVE);
        Person saved = personRepository.save(person);
        log.info("Created new person {} from family link request {}", saved.getId(), request.getId());
        return saved;
    }

    // ==================== HELPERS ====================

    private Person resolveCurrentPerson() {
        User user = authorizationService.getCurrentUser();
        if (user == null) {
            throw new IllegalStateException("Not authenticated");
        }
        Person person = user.getPerson();
        if (person == null) {
            throw new IllegalStateException("Your account is not linked to a member profile.");
        }
        return person;
    }

    private FamilyLinkRequest find(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Family request not found: " + id));
    }

    private FamilyLinkRequest requirePending(Long id) {
        FamilyLinkRequest request = find(id);
        if (!FamilyLinkRequest.Status.PENDING.name().equals(request.getStatus())) {
            throw new IllegalStateException("This family request has already been reviewed.");
        }
        return request;
    }

    private void markReviewed(FamilyLinkRequest request, FamilyLinkRequest.Status status,
                              String reviewedBy, String rejectionReason) {
        request.setStatus(status.name());
        request.setReviewedAt(LocalDateTime.now());
        request.setReviewedBy(reviewedBy);
        request.setRejectionReason(rejectionReason);
    }

    private List<FamilyLinkRequestDTO> toDTOs(List<FamilyLinkRequest> requests) {
        return requests.stream().map(this::toDTO).collect(Collectors.toList());
    }

    private FamilyLinkRequestDTO toDTO(FamilyLinkRequest request) {
        FamilyLinkRequestDTO dto = new FamilyLinkRequestDTO();
        dto.setId(request.getId());
        dto.setRequesterPersonId(request.getRequesterPersonId());
        dto.setStatus(request.getStatus());
        dto.setFirstName(request.getFirstName());
        dto.setLastName(request.getLastName());
        dto.setDateOfBirth(request.getDateOfBirth());
        dto.setIdNumber(request.getIdNumber());
        dto.setGender(request.getGender());
        dto.setEmail(request.getEmail());
        dto.setPhone(request.getPhone());
        dto.setPhoneSecondary(request.getPhoneSecondary());
        dto.setRelationshipType(request.getRelationshipType());
        dto.setMemberNote(request.getMemberNote());
        dto.setReviewedAt(request.getReviewedAt());
        dto.setReviewedBy(request.getReviewedBy());
        dto.setRejectionReason(request.getRejectionReason());
        dto.setSubmittedAt(request.getSubmittedAt());

        Person requester = personRepository.findById(request.getRequesterPersonId()).orElse(null);
        if (requester != null) {
            dto.setRequesterName(fullName(requester));
            dto.setRequesterEmail(requester.getEmail());
        }

        Match match = resolveMatch(request.getOrganizationId(), request.getFirstName(), request.getLastName(),
                request.getDateOfBirth(), request.getIdNumber(), request.getRequesterPersonId());
        if (match.person == null && request.getMatchedPersonId() != null) {
            Person stored = personRepository.findById(request.getMatchedPersonId()).orElse(null);
            if (stored != null) {
                match = new Match(stored, FamilyLinkRequestDTO.MATCH_EXISTING, "STORED");
            }
        }
        dto.setMatchType(match.matchType);
        dto.setMatchedOn(match.matchedOn);
        if (match.person != null) {
            dto.setMatchedPersonId(match.person.getId());
            dto.setMatchedPersonName(fullName(match.person));
        }
        return dto;
    }

    private String fullName(Person person) {
        String first = person.getFirstName() != null ? person.getFirstName() : "";
        String last = person.getLastName() != null ? person.getLastName() : "";
        String name = (first + " " + last).trim();
        return name.isEmpty() ? null : name;
    }

    private static String normalizeRelationship(String relationshipType) {
        String value = trimToNull(relationshipType);
        if (value != null && value.equalsIgnoreCase(FamilyLinkRequest.Relation.SPOUSE)) {
            return FamilyLinkRequest.Relation.SPOUSE;
        }
        return FamilyLinkRequest.Relation.CHILD;
    }

    private static String normalizeGender(String gender) {
        String value = trimToNull(gender);
        return value == null ? null : value.toUpperCase(Locale.ROOT);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static final class Match {
        private final Person person;
        private final String matchType;
        private final String matchedOn;

        private Match(Person person, String matchType, String matchedOn) {
            this.person = person;
            this.matchType = matchType;
            this.matchedOn = matchedOn;
        }
    }
}
