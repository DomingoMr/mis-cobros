# Deployment Guide

This project targets Polygon Amoy first and Polygon Mainnet after audit, operational rehearsals,
and test coverage gates have passed.

For local application development, use Hardhat Network. It gives the backend a real JSON-RPC
endpoint without depending on Polygon Amoy or spending testnet funds.

## Environment

Copy `.env.example` to `.env` and fill in:

- `DEPLOYER_PRIVATE_KEY`: EOA or deployer key controlled by the release process.
- `ADMIN_ADDRESS`: multisig or operational admin address that will receive contract roles.
- `POLYGON_AMOY_RPC_URL`: Polygon Amoy RPC endpoint.
- `POLYGON_MAINNET_RPC_URL`: Polygon Mainnet RPC endpoint.
- `POLYGONSCAN_API_KEY`: API key for contract verification.

The deployer account only needs deployment gas if `ADMIN_ADDRESS` is set to a separate multisig.

## Local Hardhat

Start a local JSON-RPC node:

```bash
npm run node:local
```

Deploy the registry in another terminal:

```bash
npm run deploy:local
```

The local deployment uses chain id `31337` and `http://127.0.0.1:8545`. The script prints the
backend environment variables. Complete `BLOCKCHAIN_RELAYER_PRIVATE_KEY` with the matching private
key printed by `npm run node:local`:

```text
BLOCKCHAIN_ENABLED=true
BLOCKCHAIN_CHAIN_ID=31337
BLOCKCHAIN_RPC_URL=http://127.0.0.1:8545
BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS=0x...
BLOCKCHAIN_RELAYER_FROM_ADDRESS=0x...
BLOCKCHAIN_RELAYER_PRIVATE_KEY=<hardhat-account-private-key>
BLOCKCHAIN_GAS_LIMIT=250000
```

Use one of the private keys printed by `npm run node:local`. By default, the deployer receives
`OPERATOR_ROLE`, so using the first Hardhat account for deployment and backend signing is the
simplest local setup.

`deploy:local` ignores `ADMIN_ADDRESS` and uses the first local Hardhat account by default. Set
`LOCAL_ADMIN_ADDRESS` only if you intentionally want another local admin/operator account.

Hardhat keeps the chain in memory. If the node process is restarted, deploy again and update
`BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS` before starting the backend.

## Amoy

```bash
npm run deploy:amoy
```

To deploy and verify in one run:

```bash
VERIFY=true npm run deploy:amoy
```

## Mainnet

Before mainnet deployment:

- Run `npm test`.
- Run `npm run coverage` and keep statement/function/branch coverage above 90%.
- Run `npm run lint:sol`.
- Run `npm run slither`.
- If Slither is not installed locally, install it with `pipx install slither-analyzer` or
  `python3 -m pip install -r requirements-dev.txt` in an isolated Python environment.
- Confirm the admin address is a production multisig or equivalent custody setup.
- Confirm backend and relayer operator addresses are known and can be granted `OPERATOR_ROLE`.

Deploy:

```bash
npm run deploy:mainnet
```

Verify:

```bash
NOTIFICATION_REGISTRY_ADDRESS=0x... ADMIN_ADDRESS=0x... npm run verify:mainnet
```

## Post-deployment role setup

The constructor grants `DEFAULT_ADMIN_ROLE`, `OPERATOR_ROLE`, and `PAUSER_ROLE` to the configured
admin. For production, use the admin account to grant:

- `OPERATOR_ROLE` to the backend account or Alchemy Gas Manager relayer signer.
- `PAUSER_ROLE` to the incident-response multisig or operational pause account.

Optionally revoke `OPERATOR_ROLE` or `PAUSER_ROLE` from the admin if separation of duties requires it.
