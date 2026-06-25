package com.miscobros.casefile.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miscobros.casefile.application.CaseFilePayload;
import com.miscobros.casefile.application.NotificationScheduleDate;
import com.miscobros.casefile.domain.BlockchainStatus;
import com.miscobros.casefile.domain.CaseFileLifecycleStatus;
import com.miscobros.commitment.application.CommitmentResult;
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
public class CaseFileRepository {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    CaseFileRepository(NamedParameterJdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public void insertCaseFile(UUID caseFileId, CaseFilePayload payload, CommitmentResult commitment) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("id", caseFileId)
            .addValue("status", CaseFileLifecycleStatus.ACTIVE.name())
            .addValue("blockchainStatus", BlockchainStatus.PENDING_ONCHAIN.name())
            .addValue("currentVersion", 1)
            .addValue("caseNumber", payload.caseNumber())
            .addValue("procedureType", payload.procedureType())
            .addValue("documentCategory", payload.documentCategory())
            .addValue("subject", payload.subject())
            .addValue("description", payload.description())
            .addValue("responsibleUnit", payload.responsibleUnit())
            .addValue("responsiblePerson", payload.responsiblePerson())
            .addValue("recipientName", payload.recipientName())
            .addValue("recipientTaxId", payload.recipientTaxId())
            .addValue("recipientPostalAddress", payload.recipientPostalAddress())
            .addValue("recipientEmail", payload.recipientEmail())
            .addValue("recipientPhone", payload.recipientPhone())
            .addValue("issuingAdministration", payload.issuingAdministration())
            .addValue("issuingUnit", payload.issuingUnit())
            .addValue("senderEmail", payload.senderEmail())
            .addValue("senderPhone", payload.senderPhone())
            .addValue("communicationTitle", payload.communicationTitle())
            .addValue("communicationBody", payload.communicationBody())
            .addValue("templateName", payload.templateName())
            .addValue("priority", payload.priority())
            .addValue("responseDeadline", payload.responseDeadline())
            .addValue("evidenceNoticeAccepted", payload.evidenceNoticeAccepted())
            .addValue("evidenceNoticeAcceptedAt", OffsetDateTime.now(ZoneOffset.UTC))
            .addValue("onchainRecordId", commitment.onchainRecordId())
            .addValue("commitment", commitment.commitment())
            .addValue("algorithm", commitment.algorithm())
            .addValue("keyId", commitment.keyId())
            .addValue("schemaVersion", commitment.schemaVersion());

        jdbcTemplate.update("""
            insert into case_files (
                id, status, blockchain_status, current_version,
                case_number, procedure_type, document_category, subject, description,
                responsible_unit, responsible_person,
                recipient_name, recipient_tax_id, recipient_postal_address, recipient_email, recipient_phone,
                issuing_administration, issuing_unit, sender_email, sender_phone,
                communication_title, communication_body, template_name, priority, response_deadline,
                evidence_notice_accepted, evidence_notice_accepted_at,
                onchain_record_id, current_commitment,
                commitment_algorithm, commitment_key_id, commitment_schema_version
            ) values (
                :id, :status, :blockchainStatus, :currentVersion,
                :caseNumber, :procedureType, :documentCategory, :subject, :description,
                :responsibleUnit, :responsiblePerson,
                :recipientName, :recipientTaxId, :recipientPostalAddress, :recipientEmail, :recipientPhone,
                :issuingAdministration, :issuingUnit, :senderEmail, :senderPhone,
                :communicationTitle, :communicationBody, :templateName, :priority, :responseDeadline,
                :evidenceNoticeAccepted, :evidenceNoticeAcceptedAt,
                :onchainRecordId, :commitment,
                :algorithm, :keyId, :schemaVersion
            )
            """, params);
    }

    public void insertVersion(UUID versionId, UUID caseFileId, CommitmentResult commitment) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("id", versionId)
            .addValue("caseFileId", caseFileId)
            .addValue("version", 1)
            .addValue("payloadDigest", commitment.payloadDigest())
            .addValue("salt", commitment.salt())
            .addValue("commitment", commitment.commitment())
            .addValue("algorithm", commitment.algorithm())
            .addValue("keyId", commitment.keyId())
            .addValue("schemaVersion", commitment.schemaVersion());

        jdbcTemplate.update("""
            insert into case_file_versions (
                id, case_file_id, version, payload_digest, salt, commitment,
                commitment_algorithm, commitment_key_id, commitment_schema_version
            ) values (
                :id, :caseFileId, :version, :payloadDigest, :salt, :commitment,
                :algorithm, :keyId, :schemaVersion
            )
            """, params);
    }

    public void insertOutbox(UUID outboxId, UUID caseFileId, String onchainRecordId, String commitment) {
        String payload = writeJson(Map.of(
            "caseFileId", caseFileId.toString(),
            "onchainRecordId", onchainRecordId,
            "commitment", commitment));

        jdbcTemplate.update("""
            insert into outbox_events (id, aggregate_id, event_type, payload, status)
            values (:id, :aggregateId, 'CREATE_CASE_FILE_ONCHAIN', :payload, 'PENDING')
            """, new MapSqlParameterSource()
            .addValue("id", outboxId)
            .addValue("aggregateId", caseFileId)
            .addValue("payload", payload));
    }

    public void insertBlockchainTransaction(UUID transactionId, UUID caseFileId) {
        insertBlockchainTransaction(transactionId, caseFileId, "CREATE_CASE_FILE");
    }

    public void insertBlockchainTransaction(UUID transactionId, UUID caseFileId, String action) {
        insertBlockchainTransaction(transactionId, caseFileId, action, null, null);
    }

    public void insertBlockchainTransaction(
        UUID transactionId,
        UUID caseFileId,
        String action,
        UUID notificationScheduleId,
        Integer notificationSequenceNumber
    ) {
        jdbcTemplate.update("""
            insert into blockchain_transactions (
                id, case_file_id, action, status, notification_schedule_id, notification_sequence_number
            ) values (
                :id, :caseFileId, :action, 'PENDING', :notificationScheduleId, :notificationSequenceNumber
            )
            """, new MapSqlParameterSource()
            .addValue("id", transactionId)
            .addValue("caseFileId", caseFileId)
            .addValue("action", action)
            .addValue("notificationScheduleId", notificationScheduleId)
            .addValue("notificationSequenceNumber", notificationSequenceNumber));
    }

    public void insertAudit(UUID auditId, UUID caseFileId) {
        insertAudit(auditId, caseFileId, "CASE_FILE_CREATED", Map.of("source", "frontend"));
    }

    public void insertAudit(UUID auditId, UUID caseFileId, String action, Map<String, String> details) {
        jdbcTemplate.update("""
            insert into audit_log (id, aggregate_id, action, actor, details)
            values (:id, :aggregateId, :action, 'local-user', :details)
            """, new MapSqlParameterSource()
            .addValue("id", auditId)
            .addValue("aggregateId", caseFileId)
            .addValue("action", action)
            .addValue("details", writeJson(details)));
    }

    public void insertNotificationSchedule(UUID caseFileId, List<NotificationScheduleDate> schedule) {
        List<MapSqlParameterSource> batch = new ArrayList<>();
        for (NotificationScheduleDate scheduleDate : schedule) {
            batch.add(notificationScheduleParams(caseFileId, scheduleDate, "EMAIL"));
            batch.add(notificationScheduleParams(caseFileId, scheduleDate, "SMS"));
        }

        jdbcTemplate.batchUpdate("""
            insert into case_file_notification_schedule (
                id, case_file_id, sequence_number, scheduled_date, channel, status
            ) values (
                :id, :caseFileId, :sequenceNumber, :scheduledDate, :channel, 'PENDING'
            )
            """, batch.toArray(MapSqlParameterSource[]::new));
    }

    private MapSqlParameterSource notificationScheduleParams(
        UUID caseFileId,
        NotificationScheduleDate scheduleDate,
        String channel
    ) {
        return new MapSqlParameterSource()
            .addValue("id", UUID.randomUUID())
            .addValue("caseFileId", caseFileId)
            .addValue("sequenceNumber", scheduleDate.sequenceNumber())
            .addValue("scheduledDate", scheduleDate.scheduledDate())
            .addValue("channel", channel);
    }

    public void insertIdempotencyRecord(String idempotencyKey, String requestHash, UUID caseFileId) {
        jdbcTemplate.update("""
            insert into idempotency_records (idempotency_key, request_hash, case_file_id)
            values (:idempotencyKey, :requestHash, :caseFileId)
            """, new MapSqlParameterSource()
            .addValue("idempotencyKey", idempotencyKey)
            .addValue("requestHash", requestHash)
            .addValue("caseFileId", caseFileId));
    }

    public Optional<IdempotencyRecord> findIdempotencyRecord(String idempotencyKey) {
        return jdbcTemplate.query("""
            select idempotency_key, request_hash, case_file_id
            from idempotency_records
            where idempotency_key = :idempotencyKey
            """, new MapSqlParameterSource("idempotencyKey", idempotencyKey), (rs, rowNum) ->
            new IdempotencyRecord(
                rs.getString("idempotency_key"),
                rs.getString("request_hash"),
                rs.getObject("case_file_id", UUID.class)))
            .stream()
            .findFirst();
    }

    public List<NotificationScheduleRecord> findNotificationScheduleByCaseFileId(UUID caseFileId) {
        return jdbcTemplate.query("""
            select sequence_number, scheduled_date, channel, status,
                   provider, provider_message_id, sent_at, last_error_message
            from case_file_notification_schedule
            where case_file_id = :caseFileId
            order by sequence_number asc, channel asc
            """, new MapSqlParameterSource("caseFileId", caseFileId), (rs, rowNum) -> toNotificationScheduleRecord(rs));
    }

    public List<NotificationDispatchRecord> findDueNotificationDispatches(LocalDate today, int limit) {
        return jdbcTemplate.query("""
            select ns.id, ns.case_file_id, ns.sequence_number, ns.scheduled_date, ns.channel,
                   cf.recipient_email, cf.recipient_phone, cf.case_number, cf.subject,
                   cf.sender_email, cf.sender_phone
            from case_file_notification_schedule ns
            join case_files cf on cf.id = ns.case_file_id
            where ns.status in ('PENDING', 'FAILED_RETRYABLE')
              and ns.scheduled_date <= :today
              and cf.status = 'ACTIVE'
              and cf.blockchain_status = 'SENT'
            order by ns.scheduled_date asc, ns.case_file_id asc, ns.sequence_number asc, ns.channel asc
            limit :limit
            """, new MapSqlParameterSource()
            .addValue("today", today)
            .addValue("limit", limit), (rs, rowNum) -> toNotificationDispatchRecord(rs));
    }

    public List<NotificationDispatchRecord> findNextNotificationDispatchesByCaseFileId(UUID caseFileId) {
        return jdbcTemplate.query("""
            select ns.id, ns.case_file_id, ns.sequence_number, ns.scheduled_date, ns.channel,
                   cf.recipient_email, cf.recipient_phone, cf.case_number, cf.subject,
                   cf.sender_email, cf.sender_phone
            from case_file_notification_schedule ns
            join case_files cf on cf.id = ns.case_file_id
            where ns.status in ('PENDING', 'FAILED_RETRYABLE')
              and ns.case_file_id = :caseFileId
              and cf.status = 'ACTIVE'
              and ns.sequence_number = (
                  select min(sequence_number)
                  from case_file_notification_schedule
                  where case_file_id = :caseFileId and status in ('PENDING', 'FAILED_RETRYABLE')
              )
            order by ns.channel asc
            """, new MapSqlParameterSource("caseFileId", caseFileId), (rs, rowNum) -> toNotificationDispatchRecord(rs));
    }

    public void markNotificationScheduleSent(UUID scheduleId, String provider, String providerMessageId) {
        jdbcTemplate.update("""
            update case_file_notification_schedule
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
            update case_file_notification_schedule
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
            update case_file_notification_schedule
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

    public boolean allNotificationSchedulesFinal(UUID caseFileId, int sequenceNumber) {
        Long pendingCount = jdbcTemplate.queryForObject("""
            select count(*)
            from case_file_notification_schedule
            where case_file_id = :caseFileId
              and sequence_number = :sequenceNumber
              and status not in ('SENT', 'SKIPPED')
            """, new MapSqlParameterSource()
            .addValue("caseFileId", caseFileId)
            .addValue("sequenceNumber", sequenceNumber), Long.class);
        return pendingCount != null && pendingCount == 0;
    }

    public boolean hasSentNotificationChannel(UUID caseFileId, int sequenceNumber) {
        Long sentCount = jdbcTemplate.queryForObject("""
            select count(*)
            from case_file_notification_schedule
            where case_file_id = :caseFileId
              and sequence_number = :sequenceNumber
              and status = 'SENT'
            """, new MapSqlParameterSource()
            .addValue("caseFileId", caseFileId)
            .addValue("sequenceNumber", sequenceNumber), Long.class);
        return sentCount != null && sentCount > 0;
    }

    public boolean hasSentBlockchainNotification(UUID caseFileId, int sequenceNumber) {
        Long sentCount = jdbcTemplate.queryForObject("""
            select count(*)
            from blockchain_transactions
            where case_file_id = :caseFileId
              and action = 'REGISTER_NOTIFICATION'
              and notification_sequence_number = :sequenceNumber
              and status = 'SENT'
            """, new MapSqlParameterSource()
            .addValue("caseFileId", caseFileId)
            .addValue("sequenceNumber", sequenceNumber), Long.class);
        return sentCount != null && sentCount > 0;
    }

    public List<BlockchainTransactionRecord> findBlockchainTransactionsByCaseFileId(UUID caseFileId) {
        return jdbcTemplate.query("""
            select id, action, status, chain_id, contract_address, from_address, tx_hash,
                   error_message, attempts, notification_schedule_id, notification_sequence_number,
                   created_at, updated_at
            from blockchain_transactions
            where case_file_id = :caseFileId
            order by created_at asc, action asc
            """, new MapSqlParameterSource("caseFileId", caseFileId), (rs, rowNum) ->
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

    public List<CaseFileSummaryRecord> findAllSummaries() {
        return jdbcTemplate.query("""
            select id, case_number, subject, procedure_type, recipient_name,
                   response_deadline, status, blockchain_status, created_at
            from case_files
            order by created_at desc
            """, (rs, rowNum) ->
            new CaseFileSummaryRecord(
                rs.getObject("id", UUID.class),
                rs.getString("case_number"),
                rs.getString("subject"),
                rs.getString("procedure_type"),
                rs.getString("recipient_name"),
                rs.getObject("response_deadline", java.time.LocalDate.class),
                rs.getString("status"),
                rs.getString("blockchain_status"),
                rs.getTimestamp("created_at").toInstant()));
    }

    public Optional<CaseFileDetailRecord> findDetailById(UUID id) {
        return jdbcTemplate.query("""
            select cf.id, cf.status, cf.blockchain_status, cf.onchain_record_id, cf.current_commitment,
                   bt.tx_hash, cf.case_number, cf.procedure_type, cf.document_category, cf.subject,
                   cf.description, cf.responsible_unit, cf.responsible_person, cf.response_deadline,
                   cf.template_name, cf.priority, cf.communication_title, cf.communication_body,
                   cf.created_at, cf.recipient_name, cf.recipient_tax_id, cf.recipient_postal_address,
                   cf.recipient_email, cf.recipient_phone, cf.issuing_administration, cf.issuing_unit,
                   cf.sender_email, cf.sender_phone
            from case_files cf
            left join blockchain_transactions bt
                on bt.case_file_id = cf.id and bt.action = 'CREATE_CASE_FILE'
            where cf.id = :id
            """, new MapSqlParameterSource("id", id), (rs, rowNum) ->
            new CaseFileDetailRecord(
                rs.getObject("id", UUID.class),
                rs.getString("status"),
                rs.getString("blockchain_status"),
                rs.getString("onchain_record_id"),
                rs.getString("current_commitment"),
                rs.getString("tx_hash"),
                rs.getString("case_number"),
                rs.getString("procedure_type"),
                rs.getString("document_category"),
                rs.getString("subject"),
                rs.getString("description"),
                rs.getString("responsible_unit"),
                rs.getString("responsible_person"),
                rs.getObject("response_deadline", java.time.LocalDate.class),
                rs.getString("template_name"),
                rs.getString("priority"),
                rs.getString("communication_title"),
                rs.getString("communication_body"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getString("recipient_name"),
                rs.getString("recipient_tax_id"),
                rs.getString("recipient_postal_address"),
                rs.getString("recipient_email"),
                rs.getString("recipient_phone"),
                rs.getString("issuing_administration"),
                rs.getString("issuing_unit"),
                rs.getString("sender_email"),
                rs.getString("sender_phone")))
            .stream()
            .findFirst();
    }

    public Optional<CaseFileLifecycleStatus> findLifecycleStatusById(UUID id) {
        return jdbcTemplate.query("""
            select status
            from case_files
            where id = :id
            """, new MapSqlParameterSource("id", id), (rs, rowNum) ->
            CaseFileLifecycleStatus.valueOf(rs.getString("status")))
            .stream()
            .findFirst();
    }

    public void updateLifecycleStatus(UUID caseFileId, CaseFileLifecycleStatus status) {
        jdbcTemplate.update("""
            update case_files
            set status = :status, updated_at = now()
            where id = :caseFileId
            """, new MapSqlParameterSource()
            .addValue("caseFileId", caseFileId)
            .addValue("status", status.name()));
    }

    public Optional<CaseFileRecord> findResponseById(UUID id) {
        return jdbcTemplate.query("""
            select cf.id, cf.status, cf.blockchain_status, cf.onchain_record_id, cf.current_commitment,
                   bt.tx_hash, cf.case_number, cf.subject, cf.procedure_type, cf.recipient_name,
                   cf.response_deadline, cf.created_at
            from case_files cf
            left join blockchain_transactions bt
                on bt.case_file_id = cf.id and bt.action = 'CREATE_CASE_FILE'
            where cf.id = :id
            """, new MapSqlParameterSource("id", id), (rs, rowNum) -> toRecord(rs))
            .stream()
            .findFirst();
    }

    public Optional<PendingBlockchainCaseFile> findPendingBlockchainCaseFile(UUID id) {
        return jdbcTemplate.query("""
            select id, onchain_record_id, current_commitment
            from case_files
            where id = :id and blockchain_status = 'PENDING_ONCHAIN'
            """, new MapSqlParameterSource("id", id), (rs, rowNum) ->
            new PendingBlockchainCaseFile(
                rs.getObject("id", UUID.class),
                rs.getString("onchain_record_id"),
                rs.getString("current_commitment")))
            .stream()
            .findFirst();
    }

    public Optional<PendingBlockchainCaseFile> findBlockchainCaseFileById(UUID id) {
        return jdbcTemplate.query("""
            select id, onchain_record_id, current_commitment
            from case_files
            where id = :id
            """, new MapSqlParameterSource("id", id), (rs, rowNum) ->
            new PendingBlockchainCaseFile(
                rs.getObject("id", UUID.class),
                rs.getString("onchain_record_id"),
                rs.getString("current_commitment")))
            .stream()
            .findFirst();
    }

    public void markBlockchainSent(UUID caseFileId, long chainId, String contractAddress, String fromAddress, String txHash) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("caseFileId", caseFileId)
            .addValue("chainId", chainId)
            .addValue("contractAddress", contractAddress)
            .addValue("fromAddress", fromAddress)
            .addValue("txHash", txHash);

        jdbcTemplate.update("""
            update case_files
            set blockchain_status = 'SENT', updated_at = now()
            where id = :caseFileId
            """, params);
        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'SENT', chain_id = :chainId, contract_address = :contractAddress,
                from_address = :fromAddress, tx_hash = :txHash, attempts = attempts + 1, updated_at = now()
            where case_file_id = :caseFileId and action = 'CREATE_CASE_FILE'
            """, params);
        jdbcTemplate.update("""
            update outbox_events
            set status = 'SENT', attempts = attempts + 1, updated_at = now()
            where aggregate_id = :caseFileId and event_type = 'CREATE_CASE_FILE_ONCHAIN'
            """, params);
    }

    public void markBlockchainFailed(UUID caseFileId, String message) {
        jdbcTemplate.update("""
            update case_files
            set blockchain_status = 'FAILED_RETRYABLE', updated_at = now()
            where id = :caseFileId
            """, new MapSqlParameterSource("caseFileId", caseFileId));
        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'FAILED_RETRYABLE', error_message = :message, attempts = attempts + 1, updated_at = now()
            where case_file_id = :caseFileId and action = 'CREATE_CASE_FILE'
            """, new MapSqlParameterSource()
            .addValue("caseFileId", caseFileId)
            .addValue("message", message));
    }

    public void markBlockchainActionSent(
        UUID caseFileId,
        String action,
        long chainId,
        String contractAddress,
        String fromAddress,
        String txHash
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("caseFileId", caseFileId)
            .addValue("action", action)
            .addValue("chainId", chainId)
            .addValue("contractAddress", contractAddress)
            .addValue("fromAddress", fromAddress)
            .addValue("txHash", txHash);

        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'SENT', chain_id = :chainId, contract_address = :contractAddress,
                from_address = :fromAddress, tx_hash = :txHash, attempts = attempts + 1, updated_at = now()
            where case_file_id = :caseFileId and action = :action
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

    public void markBlockchainActionFailed(UUID caseFileId, String action, String message) {
        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'FAILED_RETRYABLE', error_message = :message, attempts = attempts + 1, updated_at = now()
            where case_file_id = :caseFileId and action = :action
            """, new MapSqlParameterSource()
            .addValue("caseFileId", caseFileId)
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

    private CaseFileRecord toRecord(ResultSet rs) throws SQLException {
        return new CaseFileRecord(
            rs.getObject("id", UUID.class),
            rs.getString("status"),
            rs.getString("blockchain_status"),
            rs.getString("onchain_record_id"),
            rs.getString("current_commitment"),
            rs.getString("tx_hash"),
            rs.getString("case_number"),
            rs.getString("subject"),
            rs.getString("procedure_type"),
            rs.getString("recipient_name"),
            rs.getObject("response_deadline", java.time.LocalDate.class),
            rs.getTimestamp("created_at").toInstant());
    }

    private NotificationDispatchRecord toNotificationDispatchRecord(ResultSet rs) throws SQLException {
        return new NotificationDispatchRecord(
            rs.getObject("id", UUID.class),
            rs.getObject("case_file_id", UUID.class),
            rs.getInt("sequence_number"),
            rs.getObject("scheduled_date", java.time.LocalDate.class),
            rs.getString("channel"),
            rs.getString("recipient_email"),
            rs.getString("recipient_phone"),
            rs.getString("case_number"),
            rs.getString("subject"),
            rs.getString("sender_email"),
            rs.getString("sender_phone"));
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

    public record IdempotencyRecord(String idempotencyKey, String requestHash, UUID caseFileId) {
    }
}
