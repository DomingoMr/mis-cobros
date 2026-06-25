import { ethers } from "hardhat";
import { deployNotificationEvidenceRegistry } from "./deployNotificationEvidenceRegistry";

async function main() {
  const [deployer] = await ethers.getSigners();
  const localAdmin = process.env.LOCAL_ADMIN_ADDRESS ?? deployer.address;

  const { address, admin } = await deployNotificationEvidenceRegistry({
    admin: localAdmin,
  });

  console.log("");
  console.log("Backend local blockchain environment:");
  console.log("BLOCKCHAIN_ENABLED=true");
  console.log("BLOCKCHAIN_CHAIN_ID=31337");
  console.log("BLOCKCHAIN_RPC_URL=http://127.0.0.1:8545");
  console.log(`BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS=${address}`);
  console.log(`BLOCKCHAIN_RELAYER_FROM_ADDRESS=${admin}`);
  console.log("BLOCKCHAIN_RELAYER_PRIVATE_KEY=<hardhat-account-private-key>");
  console.log("BLOCKCHAIN_GAS_LIMIT=250000");
  console.log("");
  console.log(`Admin/operator address: ${admin}`);
  console.log(
    "Use the matching private key printed by `npx hardhat node` for BLOCKCHAIN_RELAYER_PRIVATE_KEY.",
  );
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
