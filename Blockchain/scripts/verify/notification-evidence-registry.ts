import { run } from "hardhat";

async function main() {
  const address =
    process.env.NOTIFICATION_EVIDENCE_REGISTRY_ADDRESS ??
    process.env.BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS;
  const admin = process.env.ADMIN_ADDRESS;

  if (!address) {
    throw new Error("Missing NOTIFICATION_EVIDENCE_REGISTRY_ADDRESS");
  }

  if (!admin) {
    throw new Error("Missing ADMIN_ADDRESS used in the constructor");
  }

  await run("verify:verify", {
    address,
    constructorArguments: [admin],
  });
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
