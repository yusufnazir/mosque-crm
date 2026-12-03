package com.mosque.crm.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Read model for a member-submitted profile change. Carries both the proposed values and the
 * current values of the person so the admin UI can render a before/after comparison.
 */
public class PersonChangeRequestDTO {

    private Long id;
    private Long personId;
    private String memberName;
    private String memberEmail;
    private String status;

    // Proposed values
    private String firstName;
    private String lastName;
    private String gender;
    private LocalDate dateOfBirth;
    private String email;
    private String phone;
    private String phoneSecondary;
    private String address;
    private String city;
    private String country;
    private String postalCode;
    private String idNumber;

    // Current values on the person record
    private String currentFirstName;
    private String currentLastName;
    private String currentGender;
    private LocalDate currentDateOfBirth;
    private String currentEmail;
    private String currentPhone;
    private String currentPhoneSecondary;
    private String currentAddress;
    private String currentCity;
    private String currentCountry;
    private String currentPostalCode;
    private String currentIdNumber;

    /** Names of the fields that actually differ from the current record. */
    private List<String> changedFields = new ArrayList<>();

    private String memberNote;
    private LocalDateTime reviewedAt;
    private String reviewedBy;
    private String rejectionReason;
    private LocalDateTime submittedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getPersonId() { return personId; }
    public void setPersonId(Long personId) { this.personId = personId; }

    public String getMemberName() { return memberName; }
    public void setMemberName(String memberName) { this.memberName = memberName; }

    public String getMemberEmail() { return memberEmail; }
    public void setMemberEmail(String memberEmail) { this.memberEmail = memberEmail; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }

    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }

    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }

    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getPhoneSecondary() { return phoneSecondary; }
    public void setPhoneSecondary(String phoneSecondary) { this.phoneSecondary = phoneSecondary; }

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

    public String getCurrentFirstName() { return currentFirstName; }
    public void setCurrentFirstName(String currentFirstName) { this.currentFirstName = currentFirstName; }

    public String getCurrentLastName() { return currentLastName; }
    public void setCurrentLastName(String currentLastName) { this.currentLastName = currentLastName; }

    public String getCurrentGender() { return currentGender; }
    public void setCurrentGender(String currentGender) { this.currentGender = currentGender; }

    public LocalDate getCurrentDateOfBirth() { return currentDateOfBirth; }
    public void setCurrentDateOfBirth(LocalDate currentDateOfBirth) { this.currentDateOfBirth = currentDateOfBirth; }

    public String getCurrentEmail() { return currentEmail; }
    public void setCurrentEmail(String currentEmail) { this.currentEmail = currentEmail; }

    public String getCurrentPhone() { return currentPhone; }
    public void setCurrentPhone(String currentPhone) { this.currentPhone = currentPhone; }

    public String getCurrentPhoneSecondary() { return currentPhoneSecondary; }
    public void setCurrentPhoneSecondary(String currentPhoneSecondary) { this.currentPhoneSecondary = currentPhoneSecondary; }

    public String getCurrentAddress() { return currentAddress; }
    public void setCurrentAddress(String currentAddress) { this.currentAddress = currentAddress; }

    public String getCurrentCity() { return currentCity; }
    public void setCurrentCity(String currentCity) { this.currentCity = currentCity; }

    public String getCurrentCountry() { return currentCountry; }
    public void setCurrentCountry(String currentCountry) { this.currentCountry = currentCountry; }

    public String getCurrentPostalCode() { return currentPostalCode; }
    public void setCurrentPostalCode(String currentPostalCode) { this.currentPostalCode = currentPostalCode; }

    public String getCurrentIdNumber() { return currentIdNumber; }
    public void setCurrentIdNumber(String currentIdNumber) { this.currentIdNumber = currentIdNumber; }

    public List<String> getChangedFields() { return changedFields; }
    public void setChangedFields(List<String> changedFields) { this.changedFields = changedFields; }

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
