# Debt Registry Architecture

## Purpose

`DebtRegistry` stores only opaque debt identifiers and salted commitments. Personal data, debt
documents, debtor details, salts, and nonce material must stay off-chain in backend-controlled
systems that satisfy the applicable Spanish and EU data-protection requirements.

## Stored data

Each debt is keyed by a `bytes32 debtId`, expected to be derived from a backend UUID. The stored
`Debt` struct is:

```solidity
struct Debt {
  bytes32 commitment;
  DebtStatus status;
  uint64 version;
  uint64 createdAt;
  uint64 updatedAt;
}
```

`commitment` should be computed off-chain from canonical debt data plus salt/key/nonce material.
The exact commitment scheme should be versioned in backend code so future cryptographic migrations
can be performed cleanly.

## Lifecycle

Valid status transitions:

- `None -> Active` through `createDebt`.
- `Active -> Active` through `updateDebt`.
- `Active -> Closed` through `closeDebt`.
- `Active -> Cancelled` through `cancelDebt`.

Closed and cancelled debts are terminal on-chain states. Further changes should create a new
business process off-chain instead of mutating the terminal record.

Every lifecycle write increments `version` and emits a trace event containing the debt ID,
version, commitment, and operator address.

## Roles

- `DEFAULT_ADMIN_ROLE`: grants and revokes roles.
- `OPERATOR_ROLE`: creates, updates, closes, and cancels debts.
- `PAUSER_ROLE`: pauses and unpauses write operations.

For production, assign admin duties to a multisig. Grant `OPERATOR_ROLE` only to the backend or
relayer signer accounts that are allowed to submit debt lifecycle transactions.

## Privacy notes

Do not put raw UUID strings, names, DNI/NIE, emails, phone numbers, invoice details, or un-salted
hashes on-chain. Even when only hashes are stored, low-entropy data can be vulnerable to dictionary
attacks. Use a canonicalized payload plus strong random salt/nonce material managed off-chain.

## Operational notes

Pausing blocks writes but does not block reads. This allows incident response without losing public
auditability of already-recorded commitments.
