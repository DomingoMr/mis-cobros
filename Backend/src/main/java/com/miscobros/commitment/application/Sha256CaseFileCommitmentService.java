package com.miscobros.commitment.application;

import com.miscobros.casefile.application.CaseFilePayload;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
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
    private static final String COMMITMENT_DOMAIN = "MCFINTECH_NOTIFICATIONS_COMMITMENT_V2";
    private static final String LEGACY_REQUEST_DOMAIN = "MCFINTECH_NOTIFICATIONS_REQUEST_V1";
    private static final String REQUEST_DOMAIN = "MCFINTECH_NOTIFICATIONS_REQUEST_V2";
    private static final String ALGORITHM = "SHA-256-SALTED-V2";
    private static final int SCHEMA_VERSION = 2;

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
        String payloadDigest = sha256Hex(canonicalPayloadV2(payload));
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
    public String requestHash(CaseFilePayload payload, int version) {
        return switch (version) {
            case 1 -> sha256Hex(LEGACY_REQUEST_DOMAIN + "|" + canonicalPayloadV1(payload));
            case CURRENT_REQUEST_HASH_VERSION -> sha256Hex(concat(
                (REQUEST_DOMAIN + "\0").getBytes(StandardCharsets.UTF_8), canonicalPayloadV2(payload)));
            default -> throw new IllegalArgumentException("Unsupported request hash version: " + version);
        };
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

    /** Retained exactly for idempotent replays of requests recorded before version 2. */
    private static String canonicalPayloadV1(CaseFilePayload payload) {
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

    /** Fixed field order, UTF-8 byte lengths and exact strings; delimiters cannot shift fields. */
    private static byte[] canonicalPayloadV2(CaseFilePayload payload) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream output = new DataOutputStream(bytes);
            String[] fields = {
                payload.caseNumber(), payload.procedureType(), payload.documentCategory(), payload.subject(),
                payload.description(), payload.responsibleUnit(), payload.responsiblePerson(),
                payload.recipientName(), payload.recipientTaxId(), payload.recipientPostalAddress(),
                payload.recipientEmail(), payload.recipientPhone(), payload.issuingAdministration(),
                payload.issuingUnit(), payload.senderEmail(), payload.senderPhone(),
                payload.communicationTitle(), payload.communicationBody(), payload.templateName(),
                payload.priority(), payload.responseDeadline().toString(),
                Boolean.toString(payload.evidenceNoticeAccepted())
            };
            for (String field : fields) {
                if (field == null) {
                    output.writeInt(-1);
                } else {
                    byte[] encoded = field.getBytes(StandardCharsets.UTF_8);
                    output.writeInt(encoded.length);
                    output.write(encoded);
                }
            }
            output.flush();
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not serialize case-file payload", exception);
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }

    private static String sha256Hex(String value) {
        return sha256Hex(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(byte[] value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return "0x" + HexFormat.of().formatHex(digest.digest(value));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not calculate SHA-256 digest", exception);
        }
    }
}
