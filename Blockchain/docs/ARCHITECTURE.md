# Notification Evidence Registry Architecture

## Purpose

`NotificationEvidenceRegistry` stores only opaque case-file record identifiers, salted commitments
and notification timestamps. Personal data, documents, recipient details, salts, and nonce material
must stay off-chain in backend-controlled systems aligned with the applicable Spanish and EU
data-protection requirements.

## Stored data

Each case file is keyed by a `bytes32 recordId`, derived from the backend UUID without exposing the
plain identifier. The stored `CaseFile` struct is:

```solidity
struct CaseFile {
  bytes32 commitment;
  RecordStatus status;
  uint64 version;
  uint64 notificationCount;
  uint64 createdAt;
  uint64 updatedAt;
}
```

`commitment` is computed off-chain from canonical case-file and communication data plus
salt/key/nonce material. The exact commitment scheme should be versioned in backend code so future
cryptographic migrations can be performed cleanly.

## Lifecycle

Valid status transitions:

- `None -> Active` through `createCaseFile`.
- `Active -> Active` through `updateCaseFile`.
- `Active -> Closed` through `closeCaseFile`.
- `Active -> Cancelled` through `cancelCaseFile`.

Closed and cancelled records are terminal on-chain states. Further administrative activity should
create a new off-chain business process instead of mutating the terminal record.

Every lifecycle write increments `version` and emits a trace event containing the record ID,
version, commitment, and operator address. `registerNotification` increments `notificationCount`,
stores the block timestamp for that notification sequence, and emits `NotificationRegistered`.

## Roles

- `DEFAULT_ADMIN_ROLE`: grants and revokes roles.
- `OPERATOR_ROLE`: creates, updates, closes, cancels and registers notifications.
- `PAUSER_ROLE`: pauses and unpauses write operations.

For production, assign admin duties to a multisig. Grant `OPERATOR_ROLE` only to the backend or
relayer signer accounts allowed to submit evidence transactions.

## Privacy notes

Do not put raw UUID strings, names, DNI/NIE, emails, phone numbers, expediente numbers, document
content, or un-salted hashes on-chain. Even when only hashes are stored, low-entropy data can be
vulnerable to dictionary attacks. Use a canonicalized payload plus strong random salt/nonce material
managed off-chain.

## Operational notes

Pausing blocks writes but does not block reads. This allows incident response without losing public
auditability of already-recorded commitments.
