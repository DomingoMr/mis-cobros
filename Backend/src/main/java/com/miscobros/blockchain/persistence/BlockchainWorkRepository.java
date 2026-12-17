package com.miscobros.blockchain.persistence;

import com.miscobros.blockchain.application.BlockchainReceipt;
import com.miscobros.blockchain.application.PreparedBlockchainTransaction;
import com.miscobros.blockchain.config.BlockchainProperties;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BlockchainWorkRepository {
    private final NamedParameterJdbcTemplate jdbc;

    public BlockchainWorkRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<UUID> dueIds(int limit) {
        return jdbc.query("""
            select id from blockchain_transactions
            where status in ('PENDING', 'PREPARED', 'SUBMITTED', 'FAILED_RETRYABLE')
              and next_attempt_at <= now()
            order by case action when 'CREATE_CASE_FILE' then 0 when 'REGISTER_NOTIFICATION' then 1 else 2 end,
                     created_at, id limit :limit
            """, new MapSqlParameterSource("limit", limit), (rs, row) -> rs.getObject("id", UUID.class));
    }

    public List<UUID> caseIds(UUID caseFileId) {
        return jdbc.query("""
            select id from blockchain_transactions where case_file_id = :caseFileId
              and status in ('PENDING', 'PREPARED', 'SUBMITTED', 'FAILED_RETRYABLE')
            order by case action when 'CREATE_CASE_FILE' then 0 when 'REGISTER_NOTIFICATION' then 1 else 2 end,
                     created_at, id
            """, new MapSqlParameterSource("caseFileId", caseFileId), (rs, row) -> rs.getObject("id", UUID.class));
    }

    public Optional<BlockchainWorkItem> find(UUID id) {
        return jdbc.query("""
            select bt.*, cf.onchain_record_id from blockchain_transactions bt
            join case_files cf on cf.id = bt.case_file_id where bt.id = :id
            """, new MapSqlParameterSource("id", id), this::map).stream().findFirst();
    }

    public void lockRelayer() {
        jdbc.queryForObject("select lock_name from application_locks where lock_name = 'blockchain-relayer' for update",
            new MapSqlParameterSource(), String.class);
    }

    public long highestReservedNonce(long chainId, String from) {
        Long nonce = jdbc.queryForObject("""
            select max(tx_nonce) from blockchain_transactions where chain_id = :chain and lower(from_address) = :sender
            """, new MapSqlParameterSource().addValue("chain", chainId).addValue("sender", from.toLowerCase(java.util.Locale.ROOT)), Long.class);
        return nonce == null ? -1 : nonce;
    }

    public boolean hasUnresolvedConfiguration(long chainId, String from, String contract) {
        Long count = jdbc.queryForObject("""
            select count(*) from blockchain_transactions where chain_id = :chain
              and lower(from_address) = :sender and lower(contract_address) <> :contract
              and signed_raw_transaction is not null and status <> 'CONFIRMED'
            """, new MapSqlParameterSource("chain", chainId)
            .addValue("sender", from.toLowerCase(java.util.Locale.ROOT))
            .addValue("contract", contract.toLowerCase(java.util.Locale.ROOT)), Long.class);
        return count != null && count > 0;
    }

    public void prepared(BlockchainWorkItem item, PreparedBlockchainTransaction tx, BlockchainProperties properties) {
        jdbc.update("""
            update blockchain_transactions set status = 'PREPARED', signed_raw_transaction = :raw,
              tx_hash = :hash, tx_nonce = :nonce, chain_id = :chain, contract_address = :contract,
              from_address = :sender, error_message = null, updated_at = now()
            where id = :id and signed_raw_transaction is null and tx_hash is null
            """, new MapSqlParameterSource().addValue("id", item.id()).addValue("raw", tx.rawTransaction())
            .addValue("hash", tx.transactionHash()).addValue("nonce", tx.nonce().longValueExact())
            .addValue("chain", properties.chainId()).addValue("contract", properties.registryAddress())
            .addValue("sender", properties.relayerFromAddress()));
        mirror(item, "PREPARED");
    }

    public void submitted(BlockchainWorkItem item) {
        jdbc.update("""
            update blockchain_transactions set status = 'SUBMITTED', attempts = attempts + 1,
              next_attempt_at = :next, updated_at = now() where id = :id
              and status not in ('CONFIRMED', 'FAILED_FINAL')
            """, new MapSqlParameterSource("id", item.id()).addValue("next", afterSeconds(5)));
        mirror(item, "SUBMITTED");
    }

    public void confirmed(BlockchainWorkItem item, BlockchainReceipt receipt) {
        jdbc.update("""
            update blockchain_transactions set status = 'CONFIRMED', error_message = null,
              confirmed_at = now(), receipt_block_number = :block, receipt_block_hash = :hash, updated_at = now()
            where id = :id
            """, new MapSqlParameterSource("id", item.id()).addValue("block", receipt.blockNumber()).addValue("hash", receipt.blockHash()));
        mirror(item, "CONFIRMED");
        if (item.action().equals("CLOSE_CASE_FILE") || item.action().equals("CANCEL_CASE_FILE")) {
            jdbc.update("update case_files set status = :status, updated_at = now() where id = :id",
                new MapSqlParameterSource("id", item.caseFileId()).addValue("status",
                    item.action().equals("CLOSE_CASE_FILE") ? "CLOSED" : "CANCELLED"));
        }
    }

    public void failed(BlockchainWorkItem item, String error, boolean terminal) {
        String status = terminal ? "FAILED_FINAL" : item.status().equals("PREPARED") ? "PREPARED"
            : item.transactionHash() != null ? "SUBMITTED" : "FAILED_RETRYABLE";
        jdbc.update("""
            update blockchain_transactions set status = :status, error_message = :error,
              attempts = attempts + 1, next_attempt_at = :next, updated_at = now()
            where id = :id and status not in ('CONFIRMED', 'FAILED_FINAL')
            """, new MapSqlParameterSource("id", item.id()).addValue("status", status).addValue("error", error)
            .addValue("next", afterSeconds(Math.min(60, 1L << Math.min(item.attempts() + 1, 6)))));
        mirror(item, status);
    }

    public void reverted(BlockchainWorkItem item, BlockchainReceipt receipt) {
        failed(item, "Transaction reverted on-chain; review before another request", true);
        jdbc.update("""
            update blockchain_transactions set receipt_block_number = :block, receipt_block_hash = :hash where id = :id
            """, new MapSqlParameterSource("id", item.id()).addValue("block", receipt.blockNumber()).addValue("hash", receipt.blockHash()));
        if (item.action().equals("CLOSE_CASE_FILE") || item.action().equals("CANCEL_CASE_FILE")) {
            jdbc.update("update case_files set status = 'PAUSED', updated_at = now() where id = :id",
                new MapSqlParameterSource("id", item.caseFileId()));
        }
    }

    public boolean hasUnfinishedNotifications(UUID caseId) {
        Long count = jdbc.queryForObject("""
            select count(*) from blockchain_transactions where case_file_id = :id and action = 'REGISTER_NOTIFICATION'
              and status <> 'CONFIRMED'
            """, new MapSqlParameterSource("id", caseId), Long.class);
        return count != null && count > 0;
    }

    public boolean hasFailedNotifications(UUID caseId) {
        Long count = jdbc.queryForObject("""
            select count(*) from blockchain_transactions where case_file_id = :id
              and action = 'REGISTER_NOTIFICATION' and status = 'FAILED_FINAL'
            """, new MapSqlParameterSource("id", caseId), Long.class);
        return count != null && count > 0;
    }

    public void blockFinalization(BlockchainWorkItem item) {
        failed(item, "Finalization blocked by a failed evidence operation; reconciliation required", true);
        jdbc.update("update case_files set status = 'PAUSED', updated_at = now() where id = :id",
            new MapSqlParameterSource("id", item.caseFileId()));
    }

    private void mirror(BlockchainWorkItem item, String status) {
        if (!item.action().equals("CREATE_CASE_FILE")) return;
        MapSqlParameterSource params = new MapSqlParameterSource("id", item.caseFileId()).addValue("status", status);
        jdbc.update("update case_files set blockchain_status = :status, updated_at = now() where id = :id", params);
        jdbc.update("""
            update outbox_events set status = :status, attempts = attempts + 1, updated_at = now()
            where aggregate_id = :id and event_type = 'CREATE_CASE_FILE_ONCHAIN'
            """, params);
    }

    private BlockchainWorkItem map(ResultSet rs, int row) throws SQLException {
        return new BlockchainWorkItem(rs.getObject("id", UUID.class), rs.getObject("case_file_id", UUID.class),
            rs.getString("action"), rs.getObject("notification_sequence_number", Integer.class), rs.getString("status"),
            rs.getString("onchain_record_id"), rs.getString("payload_commitment"), rs.getString("signed_raw_transaction"),
            rs.getString("tx_hash"), rs.getObject("tx_nonce", Long.class), rs.getObject("chain_id", Long.class),
            rs.getString("contract_address"), rs.getString("from_address"), rs.getInt("attempts"), rs.getString("operation_key"));
    }

    private static OffsetDateTime afterSeconds(long seconds) { return OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(seconds); }
}
