package com.miscobros.debt.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miscobros.commitment.application.CommitmentResult;
import com.miscobros.debt.application.DebtPayload;
import com.miscobros.debt.application.NotificationScheduleDate;
import com.miscobros.debt.domain.BlockchainStatus;
import com.miscobros.debt.domain.DebtLifecycleStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DebtClaimRepository {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    DebtClaimRepository(NamedParameterJdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public void insertDebt(UUID debtId, DebtPayload payload, CommitmentResult commitment) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("id", debtId)
            .addValue("status", DebtLifecycleStatus.ACTIVE.name())
            .addValue("blockchainStatus", BlockchainStatus.PENDING_ONCHAIN.name())
            .addValue("currentVersion", 1)
            .addValue("debtorName", payload.debtorName())
            .addValue("debtorTaxId", payload.debtorTaxId())
            .addValue("debtorPostalAddress", payload.debtorPostalAddress())
            .addValue("debtorEmail", payload.debtorEmail())
            .addValue("debtorPhone", payload.debtorPhone())
            .addValue("creditorEmail", payload.creditorEmail())
            .addValue("creditorPhone", payload.creditorPhone())
            .addValue("creditorIban", payload.creditorIban())
            .addValue("amount", payload.amount())
            .addValue("originDate", payload.originDate())
            .addValue("reason", payload.reason())
            .addValue("disclaimerAccepted", payload.disclaimerAccepted())
            .addValue("disclaimerAcceptedAt", OffsetDateTime.now(ZoneOffset.UTC))
            .addValue("onchainDebtId", commitment.onchainDebtId())
            .addValue("commitment", commitment.commitment())
            .addValue("algorithm", commitment.algorithm())
            .addValue("keyId", commitment.keyId())
            .addValue("schemaVersion", commitment.schemaVersion());

        jdbcTemplate.update("""
            insert into debts (
                id, status, blockchain_status, current_version,
                debtor_name, debtor_tax_id, debtor_postal_address, debtor_email, debtor_phone,
                creditor_email, creditor_phone, creditor_iban,
                amount, origin_date, reason,
                disclaimer_accepted, disclaimer_accepted_at,
                onchain_debt_id, current_commitment,
                commitment_algorithm, commitment_key_id, commitment_schema_version
            ) values (
                :id, :status, :blockchainStatus, :currentVersion,
                :debtorName, :debtorTaxId, :debtorPostalAddress, :debtorEmail, :debtorPhone,
                :creditorEmail, :creditorPhone, :creditorIban,
                :amount, :originDate, :reason,
                :disclaimerAccepted, :disclaimerAcceptedAt,
                :onchainDebtId, :commitment,
                :algorithm, :keyId, :schemaVersion
            )
            """, params);
    }

    public void insertVersion(UUID versionId, UUID debtId, CommitmentResult commitment) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("id", versionId)
            .addValue("debtId", debtId)
            .addValue("version", 1)
            .addValue("payloadDigest", commitment.payloadDigest())
            .addValue("salt", commitment.salt())
            .addValue("commitment", commitment.commitment())
            .addValue("algorithm", commitment.algorithm())
            .addValue("keyId", commitment.keyId())
            .addValue("schemaVersion", commitment.schemaVersion());

        jdbcTemplate.update("""
            insert into debt_versions (
                id, debt_id, version, payload_digest, salt, commitment,
                commitment_algorithm, commitment_key_id, commitment_schema_version
            ) values (
                :id, :debtId, :version, :payloadDigest, :salt, :commitment,
                :algorithm, :keyId, :schemaVersion
            )
            """, params);
    }

    public void insertOutbox(UUID outboxId, UUID debtId, String onchainDebtId, String commitment) {
        String payload = writeJson(Map.of(
            "debtId", debtId.toString(),
            "onchainDebtId", onchainDebtId,
            "commitment", commitment));

        jdbcTemplate.update("""
            insert into outbox_events (id, aggregate_id, event_type, payload, status)
            values (:id, :aggregateId, 'CREATE_DEBT_ONCHAIN', :payload, 'PENDING')
            """, new MapSqlParameterSource()
            .addValue("id", outboxId)
            .addValue("aggregateId", debtId)
            .addValue("payload", payload));
    }

    public void insertBlockchainTransaction(UUID transactionId, UUID debtId) {
        insertBlockchainTransaction(transactionId, debtId, "CREATE_DEBT");
    }

    public void insertBlockchainTransaction(UUID transactionId, UUID debtId, String action) {
        insertBlockchainTransaction(transactionId, debtId, action, null, null);
    }

    public void insertBlockchainTransaction(
        UUID transactionId,
        UUID debtId,
        String action,
        UUID notificationScheduleId,
        Integer notificationSequenceNumber
    ) {
        jdbcTemplate.update("""
            insert into blockchain_transactions (
                id, debt_id, action, status, notification_schedule_id, notification_sequence_number
            ) values (
                :id, :debtId, :action, 'PENDING', :notificationScheduleId, :notificationSequenceNumber
            )
            """, new MapSqlParameterSource()
            .addValue("id", transactionId)
            .addValue("debtId", debtId)
            .addValue("action", action)
            .addValue("notificationScheduleId", notificationScheduleId)
            .addValue("notificationSequenceNumber", notificationSequenceNumber));
    }

    public void insertAudit(UUID auditId, UUID debtId) {
        insertAudit(auditId, debtId, "DEBT_CREATED", Map.of("source", "frontend"));
    }

    public void insertAudit(UUID auditId, UUID debtId, String action, Map<String, String> details) {
        jdbcTemplate.update("""
            insert into audit_log (id, aggregate_id, action, actor, details)
            values (:id, :aggregateId, :action, 'local-user', :details)
            """, new MapSqlParameterSource()
            .addValue("id", auditId)
            .addValue("aggregateId", debtId)
            .addValue("action", action)
            .addValue("details", writeJson(details)));
    }

    public void insertNotificationSchedule(UUID debtId, List<NotificationScheduleDate> schedule) {
        List<MapSqlParameterSource> batch = new ArrayList<>();
        for (NotificationScheduleDate scheduleDate : schedule) {
            batch.add(notificationScheduleParams(debtId, scheduleDate, "EMAIL"));
            batch.add(notificationScheduleParams(debtId, scheduleDate, "SMS"));
        }

        jdbcTemplate.batchUpdate("""
            insert into debt_notification_schedule (
                id, debt_id, sequence_number, scheduled_date, channel, status
            ) values (
                :id, :debtId, :sequenceNumber, :scheduledDate, :channel, 'PENDING'
            )
            """, batch.toArray(MapSqlParameterSource[]::new));
    }

    private MapSqlParameterSource notificationScheduleParams(
        UUID debtId,
        NotificationScheduleDate scheduleDate,
        String channel
    ) {
        return new MapSqlParameterSource()
            .addValue("id", UUID.randomUUID())
            .addValue("debtId", debtId)
            .addValue("sequenceNumber", scheduleDate.sequenceNumber())
            .addValue("scheduledDate", scheduleDate.scheduledDate())
            .addValue("channel", channel);
    }

    public void insertIdempotencyRecord(String idempotencyKey, String requestHash, UUID debtId) {
        jdbcTemplate.update("""
            insert into idempotency_records (idempotency_key, request_hash, debt_id)
            values (:idempotencyKey, :requestHash, :debtId)
            """, new MapSqlParameterSource()
            .addValue("idempotencyKey", idempotencyKey)
            .addValue("requestHash", requestHash)
            .addValue("debtId", debtId));
    }

    public Optional<IdempotencyRecord> findIdempotencyRecord(String idempotencyKey) {
        return jdbcTemplate.query("""
            select idempotency_key, request_hash, debt_id
            from idempotency_records
            where idempotency_key = :idempotencyKey
            """, new MapSqlParameterSource("idempotencyKey", idempotencyKey), (rs, rowNum) ->
            new IdempotencyRecord(
                rs.getString("idempotency_key"),
                rs.getString("request_hash"),
                rs.getObject("debt_id", UUID.class)))
            .stream()
            .findFirst();
    }

    public List<NotificationScheduleRecord> findNotificationScheduleByDebtId(UUID debtId) {
        return jdbcTemplate.query("""
            select sequence_number, scheduled_date, channel, status,
                   provider, provider_message_id, sent_at, last_error_message
            from debt_notification_schedule
            where debt_id = :debtId
            order by sequence_number asc, channel asc
            """, new MapSqlParameterSource("debtId", debtId), (rs, rowNum) -> toNotificationScheduleRecord(rs));
    }

    public List<NotificationDispatchRecord> findDueNotificationDispatches(LocalDate today, int limit) {
        return jdbcTemplate.query("""
            select ns.id, ns.debt_id, ns.sequence_number, ns.scheduled_date, ns.channel,
                   d.debtor_email, d.debtor_phone
            from debt_notification_schedule ns
            join debts d on d.id = ns.debt_id
            where ns.status in ('PENDING', 'FAILED_RETRYABLE')
              and ns.scheduled_date <= :today
              and d.status = 'ACTIVE'
              and d.blockchain_status = 'SENT'
            order by ns.scheduled_date asc, ns.debt_id asc, ns.sequence_number asc, ns.channel asc
            limit :limit
            """, new MapSqlParameterSource()
            .addValue("today", today)
            .addValue("limit", limit), (rs, rowNum) -> toNotificationDispatchRecord(rs));
    }

    public List<NotificationDispatchRecord> findNextNotificationDispatchesByDebtId(UUID debtId) {
        return jdbcTemplate.query("""
            select ns.id, ns.debt_id, ns.sequence_number, ns.scheduled_date, ns.channel,
                   d.debtor_email, d.debtor_phone
            from debt_notification_schedule ns
            join debts d on d.id = ns.debt_id
            where ns.status in ('PENDING', 'FAILED_RETRYABLE')
              and ns.debt_id = :debtId
              and d.status = 'ACTIVE'
              and d.blockchain_status = 'SENT'
              and ns.sequence_number = (
                  select min(sequence_number)
                  from debt_notification_schedule
                  where debt_id = :debtId and status in ('PENDING', 'FAILED_RETRYABLE')
              )
            order by ns.channel asc
            """, new MapSqlParameterSource("debtId", debtId), (rs, rowNum) -> toNotificationDispatchRecord(rs));
    }

    public void markNotificationScheduleSent(UUID scheduleId, String provider, String providerMessageId) {
        jdbcTemplate.update("""
            update debt_notification_schedule
            set status = 'SENT',
                provider = :provider,
                provider_message_id = :providerMessageId,
                sent_at = now(),
                last_error_message = null,
                updated_at = now()
            where id = :scheduleId
            """, new MapSqlParameterSource()
            .addValue("scheduleId", scheduleId)
            .addValue("provider", provider)
            .addValue("providerMessageId", providerMessageId));
    }

    public void markNotificationScheduleFailed(UUID scheduleId, String message) {
        jdbcTemplate.update("""
            update debt_notification_schedule
            set status = 'FAILED_RETRYABLE',
                last_error_message = :message,
                updated_at = now()
            where id = :scheduleId
            """, new MapSqlParameterSource()
            .addValue("scheduleId", scheduleId)
            .addValue("message", message));
    }

    public void markNotificationScheduleSkipped(UUID scheduleId, String provider, String message) {
        jdbcTemplate.update("""
            update debt_notification_schedule
            set status = 'SKIPPED',
                provider = :provider,
                last_error_message = :message,
                updated_at = now()
            where id = :scheduleId
            """, new MapSqlParameterSource()
            .addValue("scheduleId", scheduleId)
            .addValue("provider", provider)
            .addValue("message", message));
    }

    public boolean allNotificationSchedulesFinal(UUID debtId, int sequenceNumber) {
        Long pendingCount = jdbcTemplate.queryForObject("""
            select count(*)
            from debt_notification_schedule
            where debt_id = :debtId
              and sequence_number = :sequenceNumber
              and status not in ('SENT', 'SKIPPED')
            """, new MapSqlParameterSource()
            .addValue("debtId", debtId)
            .addValue("sequenceNumber", sequenceNumber), Long.class);
        return pendingCount != null && pendingCount == 0;
    }

    public boolean hasSentNotificationChannel(UUID debtId, int sequenceNumber) {
        Long sentCount = jdbcTemplate.queryForObject("""
            select count(*)
            from debt_notification_schedule
            where debt_id = :debtId
              and sequence_number = :sequenceNumber
              and status = 'SENT'
            """, new MapSqlParameterSource()
            .addValue("debtId", debtId)
            .addValue("sequenceNumber", sequenceNumber), Long.class);
        return sentCount != null && sentCount > 0;
    }

    public boolean hasSentBlockchainNotification(UUID debtId, int sequenceNumber) {
        Long sentCount = jdbcTemplate.queryForObject("""
            select count(*)
            from blockchain_transactions
            where debt_id = :debtId
              and action = 'REGISTER_NOTIFICATION'
              and notification_sequence_number = :sequenceNumber
              and status = 'SENT'
            """, new MapSqlParameterSource()
            .addValue("debtId", debtId)
            .addValue("sequenceNumber", sequenceNumber), Long.class);
        return sentCount != null && sentCount > 0;
    }

    public List<BlockchainTransactionRecord> findBlockchainTransactionsByDebtId(UUID debtId) {
        return jdbcTemplate.query("""
            select id, action, status, chain_id, contract_address, from_address, tx_hash,
                   error_message, attempts, notification_schedule_id, notification_sequence_number,
                   created_at, updated_at
            from blockchain_transactions
            where debt_id = :debtId
            order by created_at asc, action asc
            """, new MapSqlParameterSource("debtId", debtId), (rs, rowNum) ->
            new BlockchainTransactionRecord(
                rs.getObject("id", UUID.class),
                rs.getString("action"),
                rs.getString("status"),
                rs.getObject("chain_id", Long.class),
                rs.getString("contract_address"),
                rs.getString("from_address"),
                rs.getString("tx_hash"),
                rs.getString("error_message"),
                rs.getInt("attempts"),
                rs.getObject("notification_schedule_id", UUID.class),
                rs.getObject("notification_sequence_number", Integer.class),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()));
    }

    public List<DebtClaimSummaryRecord> findAllSummaries() {
        return jdbcTemplate.query("""
            select id, debtor_name, amount, origin_date, status, blockchain_status, created_at
            from debts
            order by created_at desc
            """, (rs, rowNum) ->
            new DebtClaimSummaryRecord(
                rs.getObject("id", UUID.class),
                rs.getString("debtor_name"),
                rs.getBigDecimal("amount"),
                rs.getObject("origin_date", java.time.LocalDate.class),
                rs.getString("status"),
                rs.getString("blockchain_status"),
                rs.getTimestamp("created_at").toInstant()));
    }

    public Optional<DebtClaimDetailRecord> findDetailById(UUID id) {
        return jdbcTemplate.query("""
            select d.id, d.status, d.blockchain_status, d.onchain_debt_id, d.current_commitment,
                   bt.tx_hash, d.amount, d.origin_date, d.reason, d.created_at,
                   d.debtor_name, d.debtor_tax_id, d.debtor_postal_address, d.debtor_email, d.debtor_phone,
                   d.creditor_email, d.creditor_phone, d.creditor_iban
            from debts d
            left join blockchain_transactions bt on bt.debt_id = d.id and bt.action = 'CREATE_DEBT'
            where d.id = :id
            """, new MapSqlParameterSource("id", id), (rs, rowNum) ->
            new DebtClaimDetailRecord(
                rs.getObject("id", UUID.class),
                rs.getString("status"),
                rs.getString("blockchain_status"),
                rs.getString("onchain_debt_id"),
                rs.getString("current_commitment"),
                rs.getString("tx_hash"),
                rs.getBigDecimal("amount"),
                rs.getObject("origin_date", java.time.LocalDate.class),
                rs.getString("reason"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getString("debtor_name"),
                rs.getString("debtor_tax_id"),
                rs.getString("debtor_postal_address"),
                rs.getString("debtor_email"),
                rs.getString("debtor_phone"),
                rs.getString("creditor_email"),
                rs.getString("creditor_phone"),
                rs.getString("creditor_iban")))
            .stream()
            .findFirst();
    }

    public Optional<DebtLifecycleStatus> findLifecycleStatusById(UUID id) {
        return jdbcTemplate.query("""
            select status
            from debts
            where id = :id
            """, new MapSqlParameterSource("id", id), (rs, rowNum) ->
            DebtLifecycleStatus.valueOf(rs.getString("status")))
            .stream()
            .findFirst();
    }

    public void updateLifecycleStatus(UUID debtId, DebtLifecycleStatus status) {
        jdbcTemplate.update("""
            update debts
            set status = :status, updated_at = now()
            where id = :debtId
            """, new MapSqlParameterSource()
            .addValue("debtId", debtId)
            .addValue("status", status.name()));
    }

    public Optional<DebtClaimRecord> findResponseById(UUID id) {
        return jdbcTemplate.query("""
            select d.id, d.status, d.blockchain_status, d.onchain_debt_id, d.current_commitment,
                   bt.tx_hash, d.amount, d.origin_date, d.created_at
            from debts d
            left join blockchain_transactions bt on bt.debt_id = d.id and bt.action = 'CREATE_DEBT'
            where d.id = :id
            """, new MapSqlParameterSource("id", id), (rs, rowNum) -> toRecord(rs))
            .stream()
            .findFirst();
    }

    public Optional<PendingBlockchainDebt> findPendingBlockchainDebt(UUID id) {
        return jdbcTemplate.query("""
            select id, onchain_debt_id, current_commitment
            from debts
            where id = :id and blockchain_status = 'PENDING_ONCHAIN'
            """, new MapSqlParameterSource("id", id), (rs, rowNum) ->
            new PendingBlockchainDebt(
                rs.getObject("id", UUID.class),
                rs.getString("onchain_debt_id"),
                rs.getString("current_commitment")))
            .stream()
            .findFirst();
    }

    public Optional<PendingBlockchainDebt> findBlockchainDebtById(UUID id) {
        return jdbcTemplate.query("""
            select id, onchain_debt_id, current_commitment
            from debts
            where id = :id
            """, new MapSqlParameterSource("id", id), (rs, rowNum) ->
            new PendingBlockchainDebt(
                rs.getObject("id", UUID.class),
                rs.getString("onchain_debt_id"),
                rs.getString("current_commitment")))
            .stream()
            .findFirst();
    }

    public void markBlockchainSent(UUID debtId, long chainId, String contractAddress, String fromAddress, String txHash) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("debtId", debtId)
            .addValue("chainId", chainId)
            .addValue("contractAddress", contractAddress)
            .addValue("fromAddress", fromAddress)
            .addValue("txHash", txHash);

        jdbcTemplate.update("""
            update debts
            set blockchain_status = 'SENT', updated_at = now()
            where id = :debtId
            """, params);
        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'SENT', chain_id = :chainId, contract_address = :contractAddress,
                from_address = :fromAddress, tx_hash = :txHash, attempts = attempts + 1, updated_at = now()
            where debt_id = :debtId and action = 'CREATE_DEBT'
            """, params);
        jdbcTemplate.update("""
            update outbox_events
            set status = 'SENT', attempts = attempts + 1, updated_at = now()
            where aggregate_id = :debtId and event_type = 'CREATE_DEBT_ONCHAIN'
            """, params);
    }

    public void markBlockchainFailed(UUID debtId, String message) {
        jdbcTemplate.update("""
            update debts
            set blockchain_status = 'FAILED_RETRYABLE', updated_at = now()
            where id = :debtId
            """, new MapSqlParameterSource("debtId", debtId));
        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'FAILED_RETRYABLE', error_message = :message, attempts = attempts + 1, updated_at = now()
            where debt_id = :debtId and action = 'CREATE_DEBT'
            """, new MapSqlParameterSource()
            .addValue("debtId", debtId)
            .addValue("message", message));
    }

    public void markBlockchainActionSent(
        UUID debtId,
        String action,
        long chainId,
        String contractAddress,
        String fromAddress,
        String txHash
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("debtId", debtId)
            .addValue("action", action)
            .addValue("chainId", chainId)
            .addValue("contractAddress", contractAddress)
            .addValue("fromAddress", fromAddress)
            .addValue("txHash", txHash);

        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'SENT', chain_id = :chainId, contract_address = :contractAddress,
                from_address = :fromAddress, tx_hash = :txHash, attempts = attempts + 1, updated_at = now()
            where debt_id = :debtId and action = :action
            """, params);
    }

    public void markBlockchainTransactionSent(
        UUID transactionId,
        long chainId,
        String contractAddress,
        String fromAddress,
        String txHash
    ) {
        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'SENT', chain_id = :chainId, contract_address = :contractAddress,
                from_address = :fromAddress, tx_hash = :txHash, attempts = attempts + 1, updated_at = now()
            where id = :transactionId
            """, new MapSqlParameterSource()
            .addValue("transactionId", transactionId)
            .addValue("chainId", chainId)
            .addValue("contractAddress", contractAddress)
            .addValue("fromAddress", fromAddress)
            .addValue("txHash", txHash));
    }

    public void markBlockchainActionFailed(UUID debtId, String action, String message) {
        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'FAILED_RETRYABLE', error_message = :message, attempts = attempts + 1, updated_at = now()
            where debt_id = :debtId and action = :action
            """, new MapSqlParameterSource()
            .addValue("debtId", debtId)
            .addValue("action", action)
            .addValue("message", message));
    }

    public void markBlockchainTransactionFailed(UUID transactionId, String message) {
        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'FAILED_RETRYABLE', error_message = :message, attempts = attempts + 1, updated_at = now()
            where id = :transactionId
            """, new MapSqlParameterSource()
            .addValue("transactionId", transactionId)
            .addValue("message", message));
    }

    private DebtClaimRecord toRecord(ResultSet rs) throws SQLException {
        return new DebtClaimRecord(
            rs.getObject("id", UUID.class),
            rs.getString("status"),
            rs.getString("blockchain_status"),
            rs.getString("onchain_debt_id"),
            rs.getString("current_commitment"),
            rs.getString("tx_hash"),
            rs.getBigDecimal("amount"),
            rs.getObject("origin_date", java.time.LocalDate.class),
            rs.getTimestamp("created_at").toInstant());
    }

    private NotificationDispatchRecord toNotificationDispatchRecord(ResultSet rs) throws SQLException {
        return new NotificationDispatchRecord(
            rs.getObject("id", UUID.class),
            rs.getObject("debt_id", UUID.class),
            rs.getInt("sequence_number"),
            rs.getObject("scheduled_date", java.time.LocalDate.class),
            rs.getString("channel"),
            rs.getString("debtor_email"),
            rs.getString("debtor_phone"));
    }

    private NotificationScheduleRecord toNotificationScheduleRecord(ResultSet rs) throws SQLException {
        return new NotificationScheduleRecord(
            rs.getInt("sequence_number"),
            rs.getObject("scheduled_date", java.time.LocalDate.class),
            rs.getString("channel"),
            rs.getString("status"),
            rs.getString("provider"),
            rs.getString("provider_message_id"),
            rs.getObject("sent_at", OffsetDateTime.class),
            rs.getString("last_error_message"));
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not serialize JSON payload", exception);
        }
    }

    public record IdempotencyRecord(String idempotencyKey, String requestHash, UUID debtId) {
    }
}
