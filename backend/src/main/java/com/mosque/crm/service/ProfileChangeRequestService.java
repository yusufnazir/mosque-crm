package com.mosque.crm.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mosque.crm.dto.PersonChangeRequestCreateDTO;
import com.mosque.crm.dto.PersonChangeRequestDTO;
import com.mosque.crm.entity.Person;
import com.mosque.crm.entity.PersonChangeRequest;
import com.mosque.crm.entity.User;
import com.mosque.crm.repository.PersonChangeRequestRepository;
import com.mosque.crm.repository.PersonRepository;

/**
 * Member self-service profile edits with tenant-admin approval.
 *
 * A member never writes directly to their {@link Person} record: the edit is stored as a
 * {@link PersonChangeRequest} and only an administrator can apply or reject it.
 */
@Service
@Transactional
public class ProfileChangeRequestService {

    private static final Logger log = LoggerFactory.getLogger(ProfileChangeRequestService.class);

    private final PersonChangeRequestRepository repository;
    private final PersonRepository personRepository;
    private final AuthorizationService authorizationService;

    public ProfileChangeRequestService(PersonChangeRequestRepository repository,
                                       PersonRepository personRepository,
                                       AuthorizationService authorizationService) {
        this.repository = repository;
        this.personRepository = personRepository;
        this.authorizationService = authorizationService;
    }

    // ==================== MEMBER ====================

    /**
     * Submit a profile change for the signed-in member.
     *
     * A member can only ever have ONE profile change request. When a pending request already
     * exists it is overwritten with the new values instead of creating a second row. If the admin
     * reviewed the request in the meantime there is no pending row anymore, so a fresh request is
     * created automatically.
     */
    public PersonChangeRequestDTO create(PersonChangeRequestCreateDTO dto) {
        Person person = resolveCurrentPerson();

        PersonChangeRequest request = repository
                .findFirstByPersonIdAndStatusOrderBySubmittedAtDesc(
                        person.getId(), PersonChangeRequest.Status.PENDING.name())
                .orElseGet(() -> {
                    PersonChangeRequest fresh = new PersonChangeRequest();
                    fresh.setOrganizationId(person.getOrganizationId());
                    fresh.setPersonId(person.getId());
                    fresh.setStatus(PersonChangeRequest.Status.PENDING.name());
                    return fresh;
                });
        boolean updating = request.getId() != null;

        request.setFirstName(trimToNull(dto.getFirstName()));
        request.setLastName(trimToNull(dto.getLastName()));
        request.setGender(trimToNull(dto.getGender()));
        request.setDateOfBirth(dto.getDateOfBirth());
        request.setEmail(normalizeEmail(dto.getEmail()));
        request.setPhone(trimToNull(dto.getPhone()));
        request.setPhoneSecondary(trimToNull(dto.getPhoneSecondary()));
        request.setAddress(trimToNull(dto.getAddress()));
        request.setCity(trimToNull(dto.getCity()));
        request.setCountry(trimToNull(dto.getCountry()));
        request.setPostalCode(trimToNull(dto.getPostalCode()));
        request.setIdNumber(trimToNull(dto.getIdNumber()));
        request.setMemberNote(trimToNull(dto.getMemberNote()));
        request.setSubmittedAt(LocalDateTime.now());

        if (computeChangedFields(request, person).isEmpty()) {
            throw new IllegalArgumentException("No changes were made to your profile.");
        }

        PersonChangeRequest saved = repository.save(request);
        log.info("Member {} {} profile change request {}", person.getId(),
                updating ? "updated" : "submitted", saved.getId());
        return toDTO(saved);
    }

    public List<PersonChangeRequestDTO> getMyRequests() {
        Person person = resolveCurrentPerson();
        return toDTOs(repository.findByPersonIdOrderBySubmittedAtDesc(person.getId()));
    }

    // ==================== ADMIN ====================

    public List<PersonChangeRequestDTO> getAll(String status) {
        List<PersonChangeRequest> requests = status != null && !status.isBlank()
                ? repository.findByStatusOrderBySubmittedAtDesc(status)
                : repository.findAllByOrderBySubmittedAtDesc();
        return toDTOs(requests);
    }

    public PersonChangeRequestDTO getById(Long id) {
        return toDTO(find(id));
    }

    public long getPendingCount() {
        return repository.countByStatus(PersonChangeRequest.Status.PENDING.name());
    }

    /**
     * Apply the proposed values to the person record.
     */
    public PersonChangeRequestDTO approve(Long id, String reviewedBy) {
        PersonChangeRequest request = requirePending(id);
        Person person = personRepository.findById(request.getPersonId())
                .orElseThrow(() -> new IllegalStateException("The member linked to this request no longer exists."));

        String newEmail = trimToNull(request.getEmail());
        if (newEmail != null) {
            personRepository.findByEmailIgnoreCase(newEmail).ifPresent(other -> {
                if (!other.getId().equals(person.getId())) {
                    throw new IllegalStateException(
                            "Another member already uses the email address " + newEmail + ".");
                }
            });
        }

        if (request.getFirstName() != null) {
            person.setFirstName(request.getFirstName());
        }
        person.setLastName(request.getLastName());
        person.setGender(request.getGender());
        person.setDateOfBirth(request.getDateOfBirth());
        person.setEmail(newEmail);
        person.setPhone(request.getPhone());
        person.setPhoneSecondary(request.getPhoneSecondary());
        person.setAddress(request.getAddress());
        person.setCity(request.getCity());
        person.setCountry(request.getCountry());
        person.setPostalCode(request.getPostalCode());
        person.setIdNumber(request.getIdNumber());

        try {
            personRepository.saveAndFlush(person);
        } catch (DataIntegrityViolationException e) {
            throw new IllegalStateException("The email address " + newEmail + " is already in use by another person.");
        }

        markReviewed(request, PersonChangeRequest.Status.APPROVED, reviewedBy, null);
        PersonChangeRequest saved = repository.save(request);
        log.info("Profile change request {} approved by {}", saved.getId(), reviewedBy);
        return toDTO(saved);
    }

    public PersonChangeRequestDTO reject(Long id, String rejectionReason, String reviewedBy) {
        PersonChangeRequest request = requirePending(id);
        markReviewed(request, PersonChangeRequest.Status.REJECTED, reviewedBy, trimToNull(rejectionReason));
        PersonChangeRequest saved = repository.save(request);
        log.info("Profile change request {} rejected by {}", saved.getId(), reviewedBy);
        return toDTO(saved);
    }

    // ==================== HELPERS ====================

    private PersonChangeRequest find(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Profile change request not found: " + id));
    }

    private PersonChangeRequest requirePending(Long id) {
        PersonChangeRequest request = find(id);
        if (!PersonChangeRequest.Status.PENDING.name().equals(request.getStatus())) {
            throw new IllegalStateException("This profile change request has already been reviewed.");
        }
        return request;
    }

    private void markReviewed(PersonChangeRequest request, PersonChangeRequest.Status status,
                              String reviewedBy, String rejectionReason) {
        request.setStatus(status.name());
        request.setReviewedAt(LocalDateTime.now());
        request.setReviewedBy(reviewedBy);
        request.setRejectionReason(rejectionReason);
    }

    public Person resolveCurrentPerson() {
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

    private List<PersonChangeRequestDTO> toDTOs(List<PersonChangeRequest> requests) {
        return requests.stream().map(this::toDTO).collect(Collectors.toList());
    }

    private PersonChangeRequestDTO toDTO(PersonChangeRequest request) {
        PersonChangeRequestDTO dto = new PersonChangeRequestDTO();
        dto.setId(request.getId());
        dto.setPersonId(request.getPersonId());
        dto.setStatus(request.getStatus());
        dto.setFirstName(request.getFirstName());
        dto.setLastName(request.getLastName());
        dto.setGender(request.getGender());
        dto.setDateOfBirth(request.getDateOfBirth());
        dto.setEmail(request.getEmail());
        dto.setPhone(request.getPhone());
        dto.setPhoneSecondary(request.getPhoneSecondary());
        dto.setAddress(request.getAddress());
        dto.setCity(request.getCity());
        dto.setCountry(request.getCountry());
        dto.setPostalCode(request.getPostalCode());
        dto.setIdNumber(request.getIdNumber());
        dto.setMemberNote(request.getMemberNote());
        dto.setReviewedAt(request.getReviewedAt());
        dto.setReviewedBy(request.getReviewedBy());
        dto.setRejectionReason(request.getRejectionReason());
        dto.setSubmittedAt(request.getSubmittedAt());

        Person person = personRepository.findById(request.getPersonId()).orElse(null);
        if (person != null) {
            dto.setMemberName(fullName(person));
            dto.setMemberEmail(person.getEmail());
            dto.setCurrentFirstName(person.getFirstName());
            dto.setCurrentLastName(person.getLastName());
            dto.setCurrentGender(person.getGender());
            dto.setCurrentDateOfBirth(person.getDateOfBirth());
            dto.setCurrentEmail(person.getEmail());
            dto.setCurrentPhone(person.getPhone());
            dto.setCurrentPhoneSecondary(person.getPhoneSecondary());
            dto.setCurrentAddress(person.getAddress());
            dto.setCurrentCity(person.getCity());
            dto.setCurrentCountry(person.getCountry());
            dto.setCurrentPostalCode(person.getPostalCode());
            dto.setCurrentIdNumber(person.getIdNumber());
            dto.setChangedFields(computeChangedFields(request, person));
        }
        return dto;
    }

    private List<String> computeChangedFields(PersonChangeRequest request, Person person) {
        List<String> changed = new ArrayList<>();
        if (!Objects.equals(request.getFirstName(), trimToNull(person.getFirstName()))) changed.add("firstName");
        if (!Objects.equals(request.getLastName(), trimToNull(person.getLastName()))) changed.add("lastName");
        if (!Objects.equals(normalizeGender(request.getGender()), normalizeGender(person.getGender()))) changed.add("gender");
        if (!Objects.equals(request.getDateOfBirth(), person.getDateOfBirth())) changed.add("dateOfBirth");
        if (!Objects.equals(normalizeEmail(request.getEmail()), normalizeEmail(person.getEmail()))) changed.add("email");
        if (!Objects.equals(request.getPhone(), trimToNull(person.getPhone()))) changed.add("phone");
        if (!Objects.equals(request.getPhoneSecondary(), trimToNull(person.getPhoneSecondary()))) changed.add("phoneSecondary");
        if (!Objects.equals(request.getAddress(), trimToNull(person.getAddress()))) changed.add("address");
        if (!Objects.equals(request.getCity(), trimToNull(person.getCity()))) changed.add("city");
        if (!Objects.equals(request.getCountry(), trimToNull(person.getCountry()))) changed.add("country");
        if (!Objects.equals(request.getPostalCode(), trimToNull(person.getPostalCode()))) changed.add("postalCode");
        if (!Objects.equals(request.getIdNumber(), trimToNull(person.getIdNumber()))) changed.add("idNumber");
        return changed;
    }

    private String fullName(Person person) {
        String first = person.getFirstName() != null ? person.getFirstName() : "";
        String last = person.getLastName() != null ? person.getLastName() : "";
        String name = (first + " " + last).trim();
        return name.isEmpty() ? null : name;
    }

    private static String normalizeGender(String gender) {
        String value = trimToNull(gender);
        if (value == null) {
            return null;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if ("M".equals(upper) || "MALE".equals(upper)) {
            return "MALE";
        }
        if ("F".equals(upper) || "V".equals(upper) || "FEMALE".equals(upper)) {
            return "FEMALE";
        }
        return upper;
    }

    private static String normalizeEmail(String email) {
        String value = trimToNull(email);
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
