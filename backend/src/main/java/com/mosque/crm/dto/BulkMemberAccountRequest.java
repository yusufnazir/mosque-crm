package com.mosque.crm.dto;

import java.util.List;

import com.mosque.crm.enums.AccountDeliveryChannel;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public class BulkMemberAccountRequest {

    @NotEmpty
    @Size(max = 10)
    private List<@NotNull @Positive Long> personIds;

    /** Which contact channel the activation link is tried on first; the other is the fallback. */
    private AccountDeliveryChannel preferredChannel = AccountDeliveryChannel.EMAIL;

    /** Attach the member guide PDF when it can be rendered (default on, as before). */
    private Boolean attachGuide = Boolean.TRUE;

    /** Attach the active membership terms / user policy PDF when one exists (default off). */
    private Boolean attachTerms = Boolean.FALSE;

    public BulkMemberAccountRequest() {
    }

    public List<Long> getPersonIds() {
        return personIds;
    }

    public void setPersonIds(List<Long> personIds) {
        this.personIds = personIds;
    }

    public AccountDeliveryChannel getPreferredChannel() {
        return preferredChannel;
    }

    public void setPreferredChannel(AccountDeliveryChannel preferredChannel) {
        this.preferredChannel = preferredChannel;
    }

    public boolean isAttachGuide() {
        return attachGuide == null || attachGuide;
    }

    public void setAttachGuide(Boolean attachGuide) {
        this.attachGuide = attachGuide;
    }

    public boolean isAttachTerms() {
        return attachTerms != null && attachTerms;
    }

    public void setAttachTerms(Boolean attachTerms) {
        this.attachTerms = attachTerms;
    }
}
