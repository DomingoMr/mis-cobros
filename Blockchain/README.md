# Notification Evidence Registry Blockchain

Smart-contract project for verifiable notification evidence on Polygon. The on-chain layer stores
only opaque case-file record IDs, salted commitments and notification timestamps; personal data,
documents and communication content remain off-chain.

## Stack

- Solidity `0.8.24`
- Hardhat with TypeScript
- OpenZeppelin Contracts 5.x
- TypeScript tests with Hardhat, Chai and TypeChain
- Solidity coverage with `solidity-coverage`
- Lint/format with Solhint and Prettier
- Static analysis hook for Slither
- GitHub Actions CI

## Contract

Main contract: [contracts/NotificationEvidenceRegistry.sol](/Users/domingo/Desktop/MisCobros/Blockchain/contracts/NotificationEvidenceRegistry.sol)

The registry stores:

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

Lifecycle:

- `createCaseFile(bytes32 recordId, bytes32 commitment)`
- `updateCaseFile(bytes32 recordId, bytes32 newCommitment)`
- `closeCaseFile(bytes32 recordId, bytes32 closingCommitment)`
- `cancelCaseFile(bytes32 recordId, bytes32 cancellationCommitment)`
- `registerNotification(bytes32 recordId)`
- `getCaseFile(bytes32 recordId)`
- `getNotificationTimestamp(bytes32 recordId, uint64 notificationId)`
- `pause()`
- `unpause()`

Every lifecycle write emits an event with `recordId`, `version`, `commitment`, and `operator`.
Every notification write emits `NotificationRegistered(recordId, notificationId, timestamp,
operator)`.

## Privacy model

Never publish personal data or low-entropy identifiers on-chain. The backend converts the case-file
UUID to an opaque `bytes32` record ID and computes commitments off-chain with salt/key/nonce
material. Keep the commitment algorithm versioned in backend code so future migrations can be
audited.

## Roles

- `DEFAULT_ADMIN_ROLE`: role administration.
- `OPERATOR_ROLE`: case-file lifecycle and notification writes, intended for backend or relayer
  signer accounts.
- `PAUSER_ROLE`: incident pause/unpause.

Use a multisig for production administration.

## Commands

```bash
npm install
npm run build
npm test
npm run coverage
npm run lint
```

Slither is an external Python tool. Install it locally with `pipx install slither-analyzer` or run it
through the configured GitHub Action:

```bash
npm run slither
```

## Deployment

Copy `.env.example` to `.env` and fill in RPC, deployer, Polygonscan, and admin variables.

Local Hardhat network:

```bash
npm run node:local
```

In another terminal:

```bash
npm run deploy:local
```

The deploy script prints the `BLOCKCHAIN_*` variables that the backend needs. Keep the Hardhat node
running while the backend uses it; if the node restarts, redeploy the contract and update
`BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS`.

Polygon Amoy:

```bash
npm run deploy:amoy
```

Polygon Mainnet:

```bash
npm run deploy:mainnet
```

See [docs/DEPLOYMENT.md](/Users/domingo/Desktop/MisCobros/Blockchain/docs/DEPLOYMENT.md) for the
release checklist and verification flow.
