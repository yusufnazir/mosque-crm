package com.mosque.crm.dto;

/**
 * Corrected contact details for a join request.
 *
 * Both fields are optional, but at least one is required — an applicant has to stay reachable,
 * and the phone number is what the WhatsApp approval message is sent to.
 */
public class JoinRequestContactDTO {

    private String email;
    private String phone;

    public JoinRequestContactDTO() {
    }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
}
