package com.mosque.crm.dto;

public class MemberAccountResultDTO {

    public enum Status {
        ELIGIBLE_EMAIL, ELIGIBLE_WHATSAPP,
        ALREADY_HAS_ACCOUNT, INACTIVE, NO_VALID_CONTACT, CONTACT_IN_USE, NOT_FOUND,
        CREATED_EMAIL, CREATED_WHATSAPP, CREATED_NO_NOTIFICATION,
        RESENT_EMAIL, RESENT_WHATSAPP, RESENT_NO_NOTIFICATION, NOT_RESENDABLE,
        PLAN_LIMIT_REACHED, FAILED
    }

    private Long personId;
    private String name;
    private String username;
    private String email;
    private String phone;
    private String phoneSecondary;
    private Status status;

    public MemberAccountResultDTO() {
    }

    public MemberAccountResultDTO(Long personId, String name, String username, Status status) {
        this(personId, name, username, null, null, null, status);
    }

    public MemberAccountResultDTO(Long personId, String name, String username, String email, String phone,
            Status status) {
        this(personId, name, username, email, phone, null, status);
    }

    public MemberAccountResultDTO(Long personId, String name, String username, String email, String phone,
            String phoneSecondary, Status status) {
        this.personId = personId;
        this.name = name;
        this.username = username;
        this.email = email;
        this.phone = phone;
        this.phoneSecondary = phoneSecondary;
        this.status = status;
    }

    public Long getPersonId() { return personId; }
    public void setPersonId(Long personId) { this.personId = personId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getPhoneSecondary() { return phoneSecondary; }
    public void setPhoneSecondary(String phoneSecondary) { this.phoneSecondary = phoneSecondary; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
}
