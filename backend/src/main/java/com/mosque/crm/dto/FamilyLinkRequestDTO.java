package com.mosque.crm.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Read model for a family link request, including the match result so the admin knows whether the
 * requested person is already an existing member.
 */
public class FamilyLinkRequestDTO {

    /** No person matched — approving the request will create a new member record. */
    public static final String MATCH_NONE = "NO_MATCH";
    /** A person matched on name and date of birth (or on ID number) — approving links that record. */
    public static final String MATCH_EXISTING = "EXISTING_MEMBER";
    /** The name matches someone but the date of birth differs — the admin should check manually. */
    public static final String MATCH_POSSIBLE = "POSSIBLE_MATCH";

    private Long id;
    private Long requesterPersonId;
    private String requesterName;
    private String requesterEmail;
    private String status;

    private String firstName;
    private String lastName;
    private LocalDate dateOfBirth;
    private String idNumber;
    private String gender;
    private String email;
    private String phone;
    private String phoneSecondary;
    private String relationshipType;

    private Long matchedPersonId;
    private String matchedPersonName;
    private String matchType;
    /** ID_NUMBER, NAME_AND_DOB or NAME_ONLY — how the match was made. */
    private String matchedOn;

    private String memberNote;
    private LocalDateTime reviewedAt;
    private String reviewedBy;
    private String rejectionReason;
    private LocalDateTime submittedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getRequesterPersonId() { return requesterPersonId; }
    public void setRequesterPersonId(Long requesterPersonId) { this.requesterPersonId = requesterPersonId; }

    public String getRequesterName() { return requesterName; }
    public void setRequesterName(String requesterName) { this.requesterName = requesterName; }

    public String getRequesterEmail() { return requesterEmail; }
    public void setRequesterEmail(String requesterEmail) { this.requesterEmail = requesterEmail; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }

    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }

    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }

    public String getIdNumber() { return idNumber; }
    public void setIdNumber(String idNumber) { this.idNumber = idNumber; }

    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getPhoneSecondary() { return phoneSecondary; }
    public void setPhoneSecondary(String phoneSecondary) { this.phoneSecondary = phoneSecondary; }

    public String getRelationshipType() { return relationshipType; }
    public void setRelationshipType(String relationshipType) { this.relationshipType = relationshipType; }

    public Long getMatchedPersonId() { return matchedPersonId; }
    public void setMatchedPersonId(Long matchedPersonId) { this.matchedPersonId = matchedPersonId; }

    public String getMatchedPersonName() { return matchedPersonName; }
    public void setMatchedPersonName(String matchedPersonName) { this.matchedPersonName = matchedPersonName; }

    public String getMatchType() { return matchType; }
    public void setMatchType(String matchType) { this.matchType = matchType; }

    public String getMatchedOn() { return matchedOn; }
    public void setMatchedOn(String matchedOn) { this.matchedOn = matchedOn; }

    public String getMemberNote() { return memberNote; }
    public void setMemberNote(String memberNote) { this.memberNote = memberNote; }

    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }

    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }

    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }

    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
}
