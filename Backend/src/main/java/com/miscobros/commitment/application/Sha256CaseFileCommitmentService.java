package com.miscobros.commitment.application;

import com.miscobros.casefile.application.CaseFilePayload;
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
class Sha256CaseFileCommitmentService implements CaseFileCommitmentService {
    private static final String RECORD_ID_DOMAIN = "MCFINTECH_NOTIFICATIONS_RECORD_ID_V1";
    private static final String COMMITMENT_DOMAIN = "MCFINTECH_NOTIFICATIONS_COMMITMENT_V1";
    private static final String REQUEST_DOMAIN = "MCFINTECH_NOTIFICATIONS_REQUEST_V1";
    private static final String ALGORITHM = "SHA-256-SALTED-V1";
    private static final int SCHEMA_VERSION = 1;

    private final SecureRandom secureRandom = new SecureRandom();
    private final String keyId;

    Sha256CaseFileCommitmentService(@Value("${miscobros.crypto.kms-key-id:local-dev-key}") String keyId) {
        this.keyId = keyId;
    }

    @Override
    public CommitmentResult createCommitment(UUID caseFileId, CaseFilePayload payload) {
        byte[] salt = new byte[32];
        secureRandom.nextBytes(salt);

        String onchainRecordId = "0x" + HexFormat.of().formatHex(Hash.sha3(uuidBytes(caseFileId)));
        String payloadDigest = sha256Hex(canonicalPayload(payload));
        String commitmentInput = COMMITMENT_DOMAIN + "|" + onchainRecordId + "|" + payloadDigest + "|"
            + HexFormat.of().formatHex(salt);
        String commitment = sha256Hex(commitmentInput);

        return new CommitmentResult(
            onchainRecordId,
            commitment,
            payloadDigest,
            salt,
            ALGORITHM,
            keyId,
            SCHEMA_VERSION);
    }

    @Override
    public String requestHash(CaseFilePayload payload) {
        return sha256Hex(REQUEST_DOMAIN + "|" + canonicalPayload(payload));
    }

    private static byte[] uuidBytes(UUID uuid) {
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(uuid.getMostSignificantBits());
        buffer.putLong(uuid.getLeastSignificantBits());
        return concat((RECORD_ID_DOMAIN + "|").getBytes(StandardCharsets.UTF_8), buffer.array());
    }

    private static byte[] concat(byte[] left, byte[] right) {
        byte[] result = new byte[left.length + right.length];
        System.arraycopy(left, 0, result, 0, left.length);
        System.arraycopy(right, 0, result, left.length, right.length);
        return result;
    }

    private static String canonicalPayload(CaseFilePayload payload) {
        return String.join("|",
            normalize(payload.caseNumber()),
            normalize(payload.procedureType()),
            normalize(payload.documentCategory()),
            normalize(payload.subject()),
            normalize(payload.description()),
            normalize(payload.responsibleUnit()),
            normalize(payload.responsiblePerson()),
            normalize(payload.recipientName()),
            normalize(payload.recipientTaxId()),
            normalize(payload.recipientPostalAddress()),
            normalize(payload.recipientEmail()),
            normalize(payload.recipientPhone()),
            normalize(payload.issuingAdministration()),
            normalize(payload.issuingUnit()),
            normalize(payload.senderEmail()),
            normalize(payload.senderPhone()),
            normalize(payload.communicationTitle()),
            normalize(payload.communicationBody()),
            normalize(payload.templateName()),
            normalize(payload.priority()),
            payload.responseDeadline().toString(),
            Boolean.toString(payload.evidenceNoticeAccepted()));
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
