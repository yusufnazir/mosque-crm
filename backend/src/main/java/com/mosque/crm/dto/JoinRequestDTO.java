package com.mosque.crm.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

public class JoinRequestDTO {

    private Long id;
    private Long organizationId;
    private String status;
    private String firstName;
    private String lastName;
    private String email;
    private String phone;
    private String gender;
    private LocalDate dateOfBirth;
    private String address;
    private String city;
    private String country;
    private String postalCode;
    private String idNumber;
    private LocalDateTime reviewedAt;
    private String reviewedBy;
    private String rejectionReason;
    private Long personId;
    private LocalDateTime submittedAt;
    private Long termsVersionId;
    private Integer termsVersionNumber;
    private String termsTitle;
    private LocalDateTime termsAcceptedAt;
    /**
     * Only returned right after an approval that could not be emailed because the
     * applicant has no email address. Admins share this set-password link manually.
     */
    private String activationUrl;

    /** EMAIL or WHATSAPP — the channel of the message that announced the decision. */
    private String messageChannel;
    /** QUEUED, SENT or NOT_SENT. */
    private String messageStatus;
    /** The WhatsApp outbox row behind the message, when it went out over WhatsApp. */
    private Long messageOutboundId;
    /** Why nothing was sent, or the last delivery error. */
    private String messageError;
    private LocalDateTime messageAt;
    /**
     * Live WhatsApp receipt of that outbox row (0 pending … 3 read, -1 error), so the request shows
     * whether the message reached the phone instead of only that it was accepted.
     */
    private Integer messageAck;
    private String messageAckName;

    public JoinRequestDTO() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getOrganizationId() { return organizationId; }
    public void setOrganizationId(Long organizationId) { this.organizationId = organizationId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }

    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }

    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }

    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }

    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }

    public String getPostalCode() { return postalCode; }
    public void setPostalCode(String postalCode) { this.postalCode = postalCode; }

    public String getIdNumber() { return idNumber; }
    public void setIdNumber(String idNumber) { this.idNumber = idNumber; }

    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }

    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }

    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }

    public Long getPersonId() { return personId; }
    public void setPersonId(Long personId) { this.personId = personId; }

    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }

    public Long getTermsVersionId() { return termsVersionId; }
    public void setTermsVersionId(Long termsVersionId) { this.termsVersionId = termsVersionId; }

    public Integer getTermsVersionNumber() { return termsVersionNumber; }
    public void setTermsVersionNumber(Integer termsVersionNumber) { this.termsVersionNumber = termsVersionNumber; }

    public String getTermsTitle() { return termsTitle; }
    public void setTermsTitle(String termsTitle) { this.termsTitle = termsTitle; }

    public String getActivationUrl() { return activationUrl; }
    public void setActivationUrl(String activationUrl) { this.activationUrl = activationUrl; }

    public String getMessageChannel() { return messageChannel; }
    public void setMessageChannel(String messageChannel) { this.messageChannel = messageChannel; }

    public String getMessageStatus() { return messageStatus; }
    public void setMessageStatus(String messageStatus) { this.messageStatus = messageStatus; }

    public Long getMessageOutboundId() { return messageOutboundId; }
    public void setMessageOutboundId(Long messageOutboundId) { this.messageOutboundId = messageOutboundId; }

    public String getMessageError() { return messageError; }
    public void setMessageError(String messageError) { this.messageError = messageError; }

    public LocalDateTime getMessageAt() { return messageAt; }
    public void setMessageAt(LocalDateTime messageAt) { this.messageAt = messageAt; }

    public Integer getMessageAck() { return messageAck; }
    public void setMessageAck(Integer messageAck) { this.messageAck = messageAck; }

    public String getMessageAckName() { return messageAckName; }
    public void setMessageAckName(String messageAckName) { this.messageAckName = messageAckName; }

    public LocalDateTime getTermsAcceptedAt() { return termsAcceptedAt; }
    public void setTermsAcceptedAt(LocalDateTime termsAcceptedAt) { this.termsAcceptedAt = termsAcceptedAt; }
}
