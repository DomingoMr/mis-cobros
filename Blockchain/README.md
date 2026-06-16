# Debt Registry Blockchain

Smart-contract project for a commercial debt registry on Polygon. The on-chain layer stores only
opaque debt IDs and salted commitments; all personal data and debt documents must remain off-chain.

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

Main contract: [contracts/DebtRegistry.sol](/Users/domingo/Desktop/MisCobros/Blockchain/contracts/DebtRegistry.sol)

The registry stores:

```solidity
struct Debt {
  bytes32 commitment;
  DebtStatus status;
  uint64 version;
  uint64 createdAt;
  uint64 updatedAt;
  uint64 notificationCount;
}
```

Lifecycle:

- `createDebt(bytes32 debtId, bytes32 commitment)`
- `updateDebt(bytes32 debtId, bytes32 newCommitment)`
- `closeDebt(bytes32 debtId, bytes32 closingCommitment)`
- `cancelDebt(bytes32 debtId, bytes32 cancellationCommitment)`
- `registerNotification(bytes32 debtId)`
- `getDebt(bytes32 debtId)`
- `getNotificationTimestamp(bytes32 debtId, uint64 notificationId)`
- `pause()`
- `unpause()`

Every write emits a lifecycle event with `debtId`, `version`, `commitment`, and `operator`.

## Privacy model

Never publish personal data or low-entropy identifiers on-chain. The backend should convert the UUID
or business identifier to `bytes32` and compute commitments off-chain with strong random salt,
nonce, or keyed material. Keep the commitment algorithm versioned in backend code so future
migrations can be audited.

## Roles

- `DEFAULT_ADMIN_ROLE`: role administration.
- `OPERATOR_ROLE`: debt lifecycle writes, intended for backend or relayer signer accounts.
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
`BLOCKCHAIN_DEBT_REGISTRY_ADDRESS`.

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
