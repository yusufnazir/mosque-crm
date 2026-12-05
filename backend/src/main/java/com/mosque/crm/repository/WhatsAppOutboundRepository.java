package com.mosque.crm.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.mosque.crm.entity.WhatsAppOutboundMessage;

import jakarta.persistence.LockModeType;

@Repository
public interface WhatsAppOutboundRepository extends JpaRepository<WhatsAppOutboundMessage, Long> {

    Page<WhatsAppOutboundMessage> findByStatusAndDeletedAtIsNullOrderByCreatedAtDesc(String status, Pageable pageable);

    Page<WhatsAppOutboundMessage> findByCampaignIdAndDeletedAtIsNullOrderByCreatedAtAsc(String campaignId, Pageable pageable);

    Page<WhatsAppOutboundMessage> findByDeletedAtIsNullOrderByCreatedAtDesc(Pageable pageable);

    /** The outbox row a WAHA receipt belongs to (WAHA echoes the id sendText returned). */
    Optional<WhatsAppOutboundMessage> findFirstByWaMessageIdAndDeletedAtIsNullOrderByIdDesc(String waMessageId);

    Optional<WhatsAppOutboundMessage> findFirstByWaMessageIdAndChannelIdAndDeletedAtIsNullOrderByIdDesc(
            String waMessageId, Long channelId);

    /** Fallback when the send response carried no usable id: the latest send to that contact. */
    Optional<WhatsAppOutboundMessage> findFirstByChannelIdAndRecipientPhoneAndStatusAndDeletedAtIsNullOrderByIdDesc(
            Long channelId, String recipientPhone, String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM WhatsAppOutboundMessage m WHERE m.id = :id AND m.deletedAt IS NULL "
            + "AND (:organizationId IS NULL OR m.organizationId = :organizationId)")
    Optional<WhatsAppOutboundMessage> findVisibleForUpdate(
            @Param("id") Long id, @Param("organizationId") Long organizationId);

    long countByStatus(String status);

    long countByStatusAndSentAtAfter(String status, LocalDateTime after);

    /** Earliest successful send — used to work out which warm-up day the number is on. */
    @Query("SELECT MIN(m.sentAt) FROM WhatsAppOutboundMessage m WHERE m.status = 'SENT'")
    Optional<LocalDateTime> findFirstSentAt();

    /** Most recent successful send — the pacing floor of the next message is measured from it. */
    @Query("SELECT MAX(m.sentAt) FROM WhatsAppOutboundMessage m WHERE m.status = 'SENT'")
    Optional<LocalDateTime> findLastSentAt();

    /**
     * One claimable message, locked so that concurrent app instances cannot send the same row.
     * Rows queued for a disabled (or deleted) channel are skipped: that number must not be used.
     * Runs without a tenant context, so the Hibernate organization filter is not applied.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM WhatsAppOutboundMessage m "
            + "WHERE m.status = 'QUEUED' AND m.nextAttemptAt <= :now "
            + "AND EXISTS (SELECT c.id FROM WhatsAppChannel c WHERE c.id = m.channelId AND c.enabled = true) "
            + "ORDER BY m.nextAttemptAt ASC, m.id ASC")
    List<WhatsAppOutboundMessage> findDueForUpdate(@Param("now") LocalDateTime now, Pageable pageable);

    /**
     * A due message that an administrator released with "Start sending now", so it may be sent
     * even during quiet hours. Claimed the same way as {@link #findDueForUpdate}.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM WhatsAppOutboundMessage m "
            + "WHERE m.status = 'QUEUED' AND m.nextAttemptAt <= :now AND m.ignoreQuietHours = true "
            + "AND EXISTS (SELECT c.id FROM WhatsAppChannel c WHERE c.id = m.channelId AND c.enabled = true) "
            + "ORDER BY m.nextAttemptAt ASC, m.id ASC")
    List<WhatsAppOutboundMessage> findDueIgnoringQuietHoursForUpdate(
            @Param("now") LocalDateTime now, Pageable pageable);

    /**
     * Every queued message of the current organisation (the tenant filter applies), locked so a
     * queue-wide resequence cannot race the dispatcher.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM WhatsAppOutboundMessage m WHERE m.status = 'QUEUED' AND m.deletedAt IS NULL "
            + "ORDER BY m.nextAttemptAt ASC, m.id ASC")
    List<WhatsAppOutboundMessage> findQueuedForUpdate();

    /** Next queued message after a send, so its delay can be pushed out to the real send time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM WhatsAppOutboundMessage m WHERE m.status = 'QUEUED' ORDER BY m.nextAttemptAt ASC, m.id ASC")
    List<WhatsAppOutboundMessage> findNextQueued(Pageable pageable);

    /** Latest planned send time in the queue — used to keep new campaigns from bunching up. */
    @Query("SELECT MAX(m.nextAttemptAt) FROM WhatsAppOutboundMessage m WHERE m.status = 'QUEUED'")
    Optional<LocalDateTime> findLastQueuedNextAttempt();

    /**
     * Moves every due message to {@code retryAt} when a cap or the quiet window blocks sending.
     * Caps apply to the shared WhatsApp number, so this intentionally spans all organisations.
     */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE WhatsAppOutboundMessage m SET m.nextAttemptAt = :retryAt "
            + "WHERE m.status = 'QUEUED' AND m.nextAttemptAt <= :now")
    int deferDue(@Param("now") LocalDateTime now, @Param("retryAt") LocalDateTime retryAt);

    /**
     * Holds every queued message of one number until {@code retryAt} without touching the attempt
     * count: nothing left the phone, so nothing should count against the message. Used when
     * WhatsApp reports the number itself as restricted.
     */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE WhatsAppOutboundMessage m SET m.nextAttemptAt = :retryAt, m.lastError = :reason "
            + "WHERE m.status = 'QUEUED' AND m.channelId = :channelId")
    int holdChannel(@Param("channelId") Long channelId, @Param("retryAt") LocalDateTime retryAt,
                    @Param("reason") String reason);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<WhatsAppOutboundMessage> findByRecipientPhoneAndStatus(String recipientPhone, String status);

    @Query("SELECT COUNT(m) FROM WhatsAppOutboundMessage m WHERE m.recipientPhone = :phone AND m.status IN ('QUEUED', 'SENDING')")
    long countPendingForPhone(@Param("phone") String phone);

    @Query("SELECT COUNT(m) FROM WhatsAppOutboundMessage m WHERE m.recipientPhone = :phone AND m.status IN ('QUEUED', 'SENDING') "
            + "AND m.channelId = :channelId")
    long countPendingForPhoneAndChannel(@Param("phone") String phone, @Param("channelId") Long channelId);

    long countByChannelId(Long channelId);

    long countByStatusAndChannelId(String status, Long channelId);

    long countByStatusAndChannelIdAndSentAtAfter(String status, Long channelId, LocalDateTime after);
}
