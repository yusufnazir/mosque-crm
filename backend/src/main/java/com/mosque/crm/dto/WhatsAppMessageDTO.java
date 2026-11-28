package com.mosque.crm.dto;

import java.time.LocalDateTime;

public class WhatsAppMessageDTO {

    private Long id;
    private String campaignId;
    private String recipientPhone;
    private String recipientName;
    private String body;
    /** File name of the document sent with this message, when it carries one. */
    private String mediaFilename;
    private String mediaMimetype;
    private String profile;
    private String status;
    private Integer attemptCount;
    private LocalDateTime nextAttemptAt;
    private String lastError;
    private String waMessageId;
    /** The number this message was queued for. */
    private Long channelId;
    private String channelLabel;
    /** The WAHA session the row was queued for (audit — a retry keeps using it). */
    private String channelSession;
    private LocalDateTime createdAt;
    private LocalDateTime sentAt;
    /** Latest WhatsApp receipt (0 pending … 3 read, -1 error); null when none arrived yet. */
    private Integer ack;
    private String ackName;
    private LocalDateTime ackedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getCampaignId() { return campaignId; }
    public void setCampaignId(String campaignId) { this.campaignId = campaignId; }

    public String getRecipientPhone() { return recipientPhone; }
    public void setRecipientPhone(String recipientPhone) { this.recipientPhone = recipientPhone; }

    public String getRecipientName() { return recipientName; }
    public void setRecipientName(String recipientName) { this.recipientName = recipientName; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    public String getMediaFilename() { return mediaFilename; }
    public void setMediaFilename(String mediaFilename) { this.mediaFilename = mediaFilename; }

    public String getMediaMimetype() { return mediaMimetype; }
    public void setMediaMimetype(String mediaMimetype) { this.mediaMimetype = mediaMimetype; }

    public String getProfile() { return profile; }
    public void setProfile(String profile) { this.profile = profile; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Integer getAttemptCount() { return attemptCount; }
    public void setAttemptCount(Integer attemptCount) { this.attemptCount = attemptCount; }

    public LocalDateTime getNextAttemptAt() { return nextAttemptAt; }
    public void setNextAttemptAt(LocalDateTime nextAttemptAt) { this.nextAttemptAt = nextAttemptAt; }

    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }

    public String getWaMessageId() { return waMessageId; }
    public void setWaMessageId(String waMessageId) { this.waMessageId = waMessageId; }

    public Long getChannelId() { return channelId; }
    public void setChannelId(Long channelId) { this.channelId = channelId; }

    public String getChannelLabel() { return channelLabel; }
    public void setChannelLabel(String channelLabel) { this.channelLabel = channelLabel; }

    public String getChannelSession() { return channelSession; }
    public void setChannelSession(String channelSession) { this.channelSession = channelSession; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getSentAt() { return sentAt; }
    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }

    public Integer getAck() { return ack; }
    public void setAck(Integer ack) { this.ack = ack; }

    public String getAckName() { return ackName; }
    public void setAckName(String ackName) { this.ackName = ackName; }

    public LocalDateTime getAckedAt() { return ackedAt; }
    public void setAckedAt(LocalDateTime ackedAt) { this.ackedAt = ackedAt; }
}
