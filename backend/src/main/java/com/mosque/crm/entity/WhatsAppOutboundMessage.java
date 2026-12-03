package com.mosque.crm.entity;

import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Filter;
import org.hibernate.annotations.UpdateTimestamp;

import com.mosque.crm.multitenancy.OrganizationAware;
import com.mosque.crm.multitenancy.OrganizationEntityListener;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One queued WhatsApp message.
 *
 * The dispatcher never sends inside the request thread: messages land here with a
 * {@code nextAttemptAt} that already contains the randomized jitter, and the scheduled
 * worker sends at most one per poll.
 */
@Entity
@Table(name = "whatsapp_outbound_messages")
@Filter(name = "organizationFilter", condition = "organization_id = :organizationId")
@EntityListeners(OrganizationEntityListener.class)
public class WhatsAppOutboundMessage implements OrganizationAware {

    public static final class Status {
        public static final String QUEUED = "QUEUED";
        public static final String SENDING = "SENDING";
        public static final String SENT = "SENT";
        public static final String FAILED = "FAILED";
        public static final String CANCELLED = "CANCELLED";
        public static final String SKIPPED = "SKIPPED";

        private Status() {
        }
    }

    public static final class Profile {
        /** Cold outreach: long randomized delay between messages. */
        public static final String COLD = "COLD";
        /** The contact replied recently: shorter delay. */
        public static final String CONVERSATION = "CONVERSATION";

        private Profile() {
        }
    }

    /**
     * WhatsApp acknowledgements, as WAHA reports them in {@code message.ack}. These describe what
     * happened <em>after</em> WAHA accepted the send, which is what {@link Status#SENT} only proves.
     */
    public static final class Ack {
        /** WhatsApp rejected the message. */
        public static final int ERROR = -1;
        /** Accepted, not yet delivered to a phone. */
        public static final int PENDING = 0;
        /** WhatsApp's servers have it. */
        public static final int SERVER = 1;
        /** The recipient's phone has it. */
        public static final int DEVICE = 2;
        /** The recipient opened the chat. */
        public static final int READ = 3;

        private Ack() {
        }

        /** Human readable name for a receipt value (used when WAHA does not send its own). */
        public static String nameOf(int ack) {
            switch (ack) {
                case ERROR: return "ERROR";
                case PENDING: return "PENDING";
                case SERVER: return "SERVER";
                case DEVICE: return "DEVICE";
                case READ: return "READ";
                default: return "UNKNOWN";
            }
        }

        /** True when {@code candidate} is further along than {@code current} (or nothing is stored yet). */
        public static boolean isProgress(Integer current, int candidate) {
            return current == null || current == ERROR || candidate > current;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id")
    private Long organizationId;

    /**
     * The number that must send this message. Resolved when the row is queued and never
     * re-resolved afterwards, so a retry can never leave from a different number.
     */
    @Column(name = "channel_id")
    private Long channelId;

    /** Audit snapshot of the WAHA session this row was queued for. */
    @Column(name = "waha_session", length = 100)
    private String wahaSession;

    @Column(name = "campaign_id", length = 64)
    private String campaignId;

    @Column(name = "recipient_phone", nullable = false, length = 32)
    private String recipientPhone;

    @Column(name = "recipient_name", length = 255)
    private String recipientName;

    @Column(name = "rendered_body", nullable = false, columnDefinition = "TEXT")
    private String renderedBody;

    /** Optional document sent instead of a plain text message (Base64, sent via WAHA sendFile). */
    @Column(name = "media_filename", length = 255)
    private String mediaFilename;

    @Column(name = "media_mimetype", length = 100)
    private String mediaMimetype;

    @Column(name = "media_data", columnDefinition = "LONGTEXT")
    private String mediaData;

    @Column(name = "profile", nullable = false, length = 20)
    private String profile = Profile.COLD;

    @Column(name = "status", nullable = false, length = 20)
    private String status = Status.QUEUED;

    @Column(name = "attempt_count", nullable = false)
    private Integer attemptCount = 0;

    @Column(name = "next_attempt_at", nullable = false)
    private LocalDateTime nextAttemptAt;

    /**
     * Set when an administrator released the queue with "Start sending now": this row may leave
     * outside the quiet-hours window. Caps and pacing still apply.
     */
    @Column(name = "ignore_quiet_hours", nullable = false)
    private boolean ignoreQuietHours = false;

    @Column(name = "last_error", length = 2000)
    private String lastError;

    @Column(name = "wa_message_id", length = 128)
    private String waMessageId;

    @Column(name = "created_by")
    private Long createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    /** Latest WhatsApp receipt: {@link Ack#PENDING} … {@link Ack#READ}, or null when none arrived. */
    @Column(name = "ack")
    private Integer ack;

    /** The receipt name exactly as WAHA sent it (SERVER / DEVICE / READ / ERROR). */
    @Column(name = "ack_name", length = 20)
    private String ackName;

    @Column(name = "acked_at")
    private LocalDateTime ackedAt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    /** Per-recipient account-activation values, kept so the queue can be re-rendered safely. */
    @Column(name = "activation_url", length = 512)
    private String activationUrl;

    @Column(name = "account_username", length = 255)
    private String accountUsername;

    @Column(name = "account_language", length = 8)
    private String accountLanguage;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public WhatsAppOutboundMessage() {
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    @Override
    public Long getOrganizationId() { return organizationId; }
    @Override
    public void setOrganizationId(Long organizationId) { this.organizationId = organizationId; }

    public Long getChannelId() { return channelId; }
    public void setChannelId(Long channelId) { this.channelId = channelId; }

    public String getWahaSession() { return wahaSession; }
    public void setWahaSession(String wahaSession) { this.wahaSession = wahaSession; }

    public String getCampaignId() { return campaignId; }
    public void setCampaignId(String campaignId) { this.campaignId = campaignId; }

    public String getRecipientPhone() { return recipientPhone; }
    public void setRecipientPhone(String recipientPhone) { this.recipientPhone = recipientPhone; }

    public String getRecipientName() { return recipientName; }
    public void setRecipientName(String recipientName) { this.recipientName = recipientName; }

    public String getRenderedBody() { return renderedBody; }
    public void setRenderedBody(String renderedBody) { this.renderedBody = renderedBody; }

    public String getMediaFilename() { return mediaFilename; }
    public void setMediaFilename(String mediaFilename) { this.mediaFilename = mediaFilename; }

    public String getMediaMimetype() { return mediaMimetype; }
    public void setMediaMimetype(String mediaMimetype) { this.mediaMimetype = mediaMimetype; }

    public String getMediaData() { return mediaData; }
    public void setMediaData(String mediaData) { this.mediaData = mediaData; }

    /** true when this row carries a document instead of a plain text message. */
    public boolean hasMedia() {
        return mediaData != null && !mediaData.isBlank();
    }

    public String getProfile() { return profile; }
    public void setProfile(String profile) { this.profile = profile; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Integer getAttemptCount() { return attemptCount; }
    public void setAttemptCount(Integer attemptCount) { this.attemptCount = attemptCount; }

    public LocalDateTime getNextAttemptAt() { return nextAttemptAt; }
    public void setNextAttemptAt(LocalDateTime nextAttemptAt) { this.nextAttemptAt = nextAttemptAt; }

    public boolean isIgnoreQuietHours() { return ignoreQuietHours; }
    public void setIgnoreQuietHours(boolean ignoreQuietHours) { this.ignoreQuietHours = ignoreQuietHours; }

    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }

    public String getWaMessageId() { return waMessageId; }
    public void setWaMessageId(String waMessageId) { this.waMessageId = waMessageId; }

    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }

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

    public LocalDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(LocalDateTime deletedAt) { this.deletedAt = deletedAt; }

    public String getActivationUrl() { return activationUrl; }
    public void setActivationUrl(String activationUrl) { this.activationUrl = activationUrl; }

    public String getAccountUsername() { return accountUsername; }
    public void setAccountUsername(String accountUsername) { this.accountUsername = accountUsername; }

    public String getAccountLanguage() { return accountLanguage; }
    public void setAccountLanguage(String accountLanguage) { this.accountLanguage = accountLanguage; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
