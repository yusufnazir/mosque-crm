package com.mosque.crm.dto;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * A member's request to add a person to their family. Only the identity data the member knows is
 * required; the service matches it against existing members and tells the admin whether the person
 * is already a member.
 */
public class FamilyLinkRequestCreateDTO {

    @NotBlank(message = "First name is required")
    private String firstName;

    @NotBlank(message = "Last name is required")
    private String lastName;

    @NotNull(message = "Date of birth is required")
    private LocalDate dateOfBirth;

    /** Optional national / CBB ID number. */
    private String idNumber;

    /** Optional contact details for the person to be added. */
    private String email;
    private String phone;
    private String phoneSecondary;

    @NotBlank(message = "Gender is required")
    private String gender;

    /** CHILD (default) or SPOUSE — the relationship of this person to the member. */
    private String relationshipType;

    private String memberNote;

    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }

    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }

    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }

    public String getIdNumber() { return idNumber; }
    public void setIdNumber(String idNumber) { this.idNumber = idNumber; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getPhoneSecondary() { return phoneSecondary; }
    public void setPhoneSecondary(String phoneSecondary) { this.phoneSecondary = phoneSecondary; }

    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }

    public String getRelationshipType() { return relationshipType; }
    public void setRelationshipType(String relationshipType) { this.relationshipType = relationshipType; }

    public String getMemberNote() { return memberNote; }
    public void setMemberNote(String memberNote) { this.memberNote = memberNote; }
}
