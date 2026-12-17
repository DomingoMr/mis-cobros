# Notification Evidence Registry

Solidity contract for recording case-file commitments and notification timestamps on an EVM
network. The backend holds the case-file content; the contract stores opaque record IDs,
commitments, lifecycle state, version counters and timestamps.

The reproducible demo and CI use a fresh **Hardhat chain 31337**, mock notifications and synthetic
data. Polygon deployment scripts are included; their presence does not establish a production
deployment or an external-provider integration test.

## Stack and verification

- Solidity 0.8.24, Hardhat 2 and TypeScript.
- OpenZeppelin Contracts 5: `AccessControl` and `Pausable`.
- Hardhat/Chai tests, TypeChain, `solidity-coverage`, Solhint and Prettier.
- The [root workflow](../.github/workflows/ci.yml) runs compilation, type checking, lint,
  tests with coverage and `npm audit --audit-level=high`.

The verified suite contains **19 tests**, with 100% statement, branch, function and line coverage
of `NotificationEvidenceRegistry.sol`. See [CI evidence and limits](../docs/CI.md). Coverage is
not a security audit. An optional `npm run slither` script exists, but Slither must be installed
separately and is **not part of the current CI or the reported validation**.

## Contract interface

Source: [NotificationEvidenceRegistry.sol](contracts/NotificationEvidenceRegistry.sol).

| Function                                             | Purpose                                                                        |
| ---------------------------------------------------- | ------------------------------------------------------------------------------ |
| `createCaseFile(recordId, commitment)`               | Create an active record with version 1.                                        |
| `updateCaseFile(recordId, newCommitment)`            | Replace the commitment of an active record and increment its version.          |
| `closeCaseFile(recordId, closingCommitment)`         | Finalize an active record as `Closed`.                                         |
| `cancelCaseFile(recordId, cancellationCommitment)`   | Finalize an active record as `Cancelled`.                                      |
| `registerNotification(recordId)`                     | Increment the notification counter and store its timestamp.                    |
| `getCaseFile(recordId)`                              | Read commitment, status, version, notification count and lifecycle timestamps. |
| `getNotificationTimestamp(recordId, notificationId)` | Read the timestamp of a recorded notification.                                 |
| `pause()` / `unpause()`                              | Suspend or resume contract writes.                                             |

Lifecycle writes emit the corresponding case-file event. Notifications emit
`NotificationRegistered(recordId, notificationId, timestamp, operator)`. Closed and cancelled
records cannot be reopened. Application-level pause/resume is distinct from pausing the contract:
the contract lifecycle has `None`, `Active`, `Closed` and `Cancelled` states.

The contract exposes `updateCaseFile`; the current HTTP API does not expose a case-file editing
endpoint. See the [API reference](../docs/API.md) for the application surface.

## Commitments and privacy

The current backend derives the opaque ID with domain-separated Keccak-256 over an internal UUID.
It hashes the exact, length-prefixed UTF-8 payload and combines that digest with a random 32-byte
salt, the record ID and a versioned domain using SHA-256 (`SHA-256-SALTED-V2`). The salt and
case-file content stay in PostgreSQL; the contract receives the final commitment.

This implementation does not use HMAC or a KMS/Vault signing service. The `KMS_KEY_ID` setting is
metadata, not evidence that such a service is integrated. Relayer signing currently uses the
configured private key in the backend.

Do not submit names, recipient addresses, documents, raw internal identifiers or low-entropy
personal-data hashes to the contract. Public record activity, operator addresses and timestamps
remain observable and linkable. A stored commitment and timestamp do not prove that a recipient
received or read a message, or establish legal validity by themselves.

## Roles

| Role                 | Authority                                            |
| -------------------- | ---------------------------------------------------- |
| `DEFAULT_ADMIN_ROLE` | Grant and revoke roles.                              |
| `OPERATOR_ROLE`      | Write case-file lifecycle changes and notifications. |
| `PAUSER_ROLE`        | Pause and unpause contract writes.                   |

The constructor grants all three roles to its nonzero admin argument. The local deployment uses
a public Hardhat test account. Public-network administration and signing require a separate
operational design; the test account must never hold real assets.

Organization ownership is enforced by the HTTP API. The contract does not store organizations
or apply tenant-level permissions; an authorized operator can write any eligible contract record.

## Local checks

Select Node 22 from the root `.nvmrc`, then run from `Blockchain/`:

```bash
npm ci
npm run build
npm run typecheck
npm run lint
npm run test:ci
```

For coverage, run `npm run coverage:ci`. It instruments build artifacts; run `npm run build`
afterward before deployment. From the repository root, `bash scripts/check.sh blockchain`
performs the complete CI sequence, including coverage, artifact restoration and the audit gate.

## Local deployment

No `.env` file or external RPC credentials are needed for the default Hardhat demo.
From `Blockchain/`, after `npm ci`:

```bash
npm run node:local -- --hostname 127.0.0.1
```

In another terminal, from the same directory:

```bash
npm run deploy:local
```

The deploy script prints the contract address and backend configuration names. Keep the node
running while the backend uses it. Restarting Hardhat discards its chain: redeploy and restart
the backend with the printed address, using a fresh demo database to avoid stale references.
The backend restricts its Hardhat profile and shipped public development key to loopback chain 31337. For the complete application walkthrough, see the [root README](../README.md).

Scripts for Polygon Amoy and mainnet are described in [DEPLOYMENT.md](docs/DEPLOYMENT.md).
They are optional external operations, not prerequisites for reviewing or running this portfolio.
