package com.miscobros.commitment.application;

import com.miscobros.debt.application.DebtPayload;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.web3j.crypto.Hash;

@Service
class Sha256DebtCommitmentService implements DebtCommitmentService {
    private static final String DEBT_ID_DOMAIN = "MISCOBROS_DEBT_ID_V1";
    private static final String COMMITMENT_DOMAIN = "MISCOBROS_DEBT_COMMITMENT_V1";
    private static final String REQUEST_DOMAIN = "MISCOBROS_DEBT_REQUEST_V1";
    private static final String ALGORITHM = "SHA-256-SALTED-V1";
    private static final int SCHEMA_VERSION = 1;

    private final SecureRandom secureRandom = new SecureRandom();
    private final String keyId;

    Sha256DebtCommitmentService(@Value("${miscobros.crypto.kms-key-id:local-dev-key}") String keyId) {
        this.keyId = keyId;
    }

    @Override
    public CommitmentResult createCommitment(UUID debtId, DebtPayload payload) {
        byte[] salt = new byte[32];
        secureRandom.nextBytes(salt);

        String onchainDebtId = "0x" + HexFormat.of().formatHex(Hash.sha3(uuidBytes(debtId)));
        String payloadDigest = sha256Hex(canonicalPayload(payload));
        String commitmentInput = COMMITMENT_DOMAIN + "|" + onchainDebtId + "|" + payloadDigest + "|"
            + HexFormat.of().formatHex(salt);
        String commitment = sha256Hex(commitmentInput);

        return new CommitmentResult(
            onchainDebtId,
            commitment,
            payloadDigest,
            salt,
            ALGORITHM,
            keyId,
            SCHEMA_VERSION);
    }

    @Override
    public String requestHash(DebtPayload payload) {
        return sha256Hex(REQUEST_DOMAIN + "|" + canonicalPayload(payload));
    }

    private static byte[] uuidBytes(UUID uuid) {
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(uuid.getMostSignificantBits());
        buffer.putLong(uuid.getLeastSignificantBits());
        return concat((DEBT_ID_DOMAIN + "|").getBytes(StandardCharsets.UTF_8), buffer.array());
    }

    private static byte[] concat(byte[] left, byte[] right) {
        byte[] result = new byte[left.length + right.length];
        System.arraycopy(left, 0, result, 0, left.length);
        System.arraycopy(right, 0, result, left.length, right.length);
        return result;
    }

    private static String canonicalPayload(DebtPayload payload) {
        return String.join("|",
            normalize(payload.debtorName()),
            normalize(payload.debtorTaxId()),
            normalize(payload.debtorPostalAddress()),
            normalize(payload.debtorEmail()),
            normalize(payload.debtorPhone()),
            normalize(payload.creditorEmail()),
            normalize(payload.creditorPhone()),
            normalize(payload.creditorIban()),
            payload.amount().setScale(2, RoundingMode.HALF_UP).toPlainString(),
            payload.originDate().toString(),
            normalize(payload.reason()),
            Boolean.toString(payload.disclaimerAccepted()));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return "0x" + HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not calculate SHA-256 digest", exception);
        }
    }
}
