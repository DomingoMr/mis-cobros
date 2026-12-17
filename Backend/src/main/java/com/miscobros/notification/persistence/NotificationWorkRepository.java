package com.miscobros.notification.persistence;

import com.miscobros.casefile.persistence.NotificationDispatchRecord;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationWorkRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public NotificationWorkRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Batch> dueBatches(boolean blockchainEnabled) {
        return jdbc.query("""
            select distinct ns.case_file_id, ns.sequence_number from case_file_notification_schedule ns
            join case_files cf on cf.id = ns.case_file_id
            where ns.status in ('PENDING','FAILED_RETRYABLE') and ns.next_attempt_at <= now()
              and ns.scheduled_date <= current_date and cf.status = 'ACTIVE'
              and (:enabled = false or cf.blockchain_status = 'CONFIRMED')
            order by ns.case_file_id, ns.sequence_number limit 50
            """, new MapSqlParameterSource("enabled", blockchainEnabled), (rs, row) ->
                new Batch(rs.getObject("case_file_id", UUID.class), rs.getInt("sequence_number")));
    }

    public List<NotificationDispatchRecord> dispatches(UUID caseId, int sequence) {
        return jdbc.query("""
            select ns.id, ns.case_file_id, ns.sequence_number, ns.scheduled_date, ns.channel,
              cf.recipient_email, cf.recipient_phone, cf.case_number, cf.subject, cf.sender_email, cf.sender_phone
            from case_file_notification_schedule ns join case_files cf on cf.id = ns.case_file_id
            where ns.case_file_id = :id and ns.sequence_number = :sequence order by ns.channel
            """, new MapSqlParameterSource("id", caseId).addValue("sequence", sequence), (rs, row) -> new NotificationDispatchRecord(
                rs.getObject("id", UUID.class), rs.getObject("case_file_id", UUID.class), rs.getInt("sequence_number"),
                rs.getObject("scheduled_date", java.time.LocalDate.class), rs.getString("channel"),
                rs.getString("recipient_email"), rs.getString("recipient_phone"), rs.getString("case_number"),
                rs.getString("subject"), rs.getString("sender_email"), rs.getString("sender_phone")));
    }

    public boolean claim(UUID id, UUID attempt, int maxAttempts) {
        return jdbc.update("""
            update case_file_notification_schedule set status = 'SENDING', attempt_id = :attempt,
              attempts = attempts + 1, delivery_started_at = now(), updated_at = now()
            where id = :id and status in ('PENDING','FAILED_RETRYABLE') and next_attempt_at <= now()
              and attempts < :max
            """, new MapSqlParameterSource("id", id).addValue("attempt", attempt).addValue("max", maxAttempts)) == 1;
    }

    public void accepted(UUID id, UUID attempt, String provider, String messageId) {
        jdbc.update("""
            update case_file_notification_schedule set status = 'SENT', provider = :provider,
              provider_message_id = :message, sent_at = now(), last_error_message = null, updated_at = now()
            where id = :id and attempt_id = :attempt and status in ('SENDING', 'DELIVERY_UNKNOWN')
            """, new MapSqlParameterSource("id", id).addValue("attempt", attempt)
            .addValue("provider", provider).addValue("message", messageId));
    }

    public void failed(UUID id, UUID attempt, String outcome, String message, int maxAttempts) {
        jdbc.update("""
            update case_file_notification_schedule set status = case
                when :outcome = 'RETRYABLE_REJECTION' and attempts < :max then 'FAILED_RETRYABLE'
                when :outcome = 'UNKNOWN' then 'DELIVERY_UNKNOWN' else 'FAILED_FINAL' end,
              last_error_message = :message, next_attempt_at = :next, updated_at = now()
            where id = :id and attempt_id = :attempt and status in ('SENDING', 'DELIVERY_UNKNOWN')
            """, new MapSqlParameterSource("id", id).addValue("attempt", attempt).addValue("outcome", outcome)
            .addValue("message", message).addValue("max", maxAttempts)
            .addValue("next", OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(10)));
    }

    public void skip(UUID id, UUID attempt) {
        jdbc.update("""
            update case_file_notification_schedule set status = 'SKIPPED', provider = 'DISABLED', updated_at = now()
            where id = :id and attempt_id = :attempt and status = 'SENDING'
            """, new MapSqlParameterSource("id", id).addValue("attempt", attempt));
    }

    public void recoverExpired(int timeoutSeconds) {
        jdbc.update("""
            update case_file_notification_schedule set status = 'DELIVERY_UNKNOWN',
              last_error_message = 'Worker interrupted during provider call; reconcile before retrying', updated_at = now()
            where status = 'SENDING' and delivery_started_at < :deadline
            """, new MapSqlParameterSource("deadline", OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(timeoutSeconds)));
    }

    public boolean hasUncertainOrSending(UUID caseId) {
        Long count = jdbc.queryForObject("""
            select count(*) from case_file_notification_schedule where case_file_id = :id
              and status in ('SENDING', 'DELIVERY_UNKNOWN')
            """, new MapSqlParameterSource("id", caseId), Long.class);
        return count != null && count > 0;
    }

    public List<Batch> completedBatches() {
        return jdbc.query("""
            select ns.case_file_id, ns.sequence_number from case_file_notification_schedule ns
            group by ns.case_file_id, ns.sequence_number
            having sum(case when ns.status not in ('SENT','SKIPPED','FAILED_FINAL') then 1 else 0 end) = 0
               and sum(case when ns.status = 'SENT' then 1 else 0 end) > 0
               and not exists (select 1 from blockchain_transactions bt where bt.case_file_id = ns.case_file_id
                   and bt.action = 'REGISTER_NOTIFICATION' and bt.notification_sequence_number = ns.sequence_number)
            order by ns.case_file_id, ns.sequence_number limit 50
            """, new MapSqlParameterSource(), (rs, row) -> new Batch(rs.getObject("case_file_id", UUID.class), rs.getInt("sequence_number")));
    }

    public record Batch(UUID caseFileId, int sequenceNumber) { }
}
