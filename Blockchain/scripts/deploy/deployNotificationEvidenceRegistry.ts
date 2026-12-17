import { ethers, network, run } from "hardhat";

export interface DeployNotificationEvidenceRegistryOptions {
  admin?: string;
  verify?: boolean;
}

export async function deployNotificationEvidenceRegistry(
  options: DeployNotificationEvidenceRegistryOptions = {},
) {
  const [deployer] = await ethers.getSigners();
  const admin = options.admin ?? deployer.address;

  if (!ethers.isAddress(admin)) {
    throw new Error(`Invalid admin address: ${admin}`);
  }

  const NotificationEvidenceRegistry = await ethers.getContractFactory(
    "NotificationEvidenceRegistry",
  );
  const registry = await NotificationEvidenceRegistry.deploy(admin);
  await registry.waitForDeployment();

  const address = await registry.getAddress();
  console.log(`NotificationEvidenceRegistry deployed to ${address}`);
  console.log(`Network: ${network.name}`);
  console.log(`Admin: ${admin}`);

  if (options.verify) {
    await registry.deploymentTransaction()?.wait(6);
    await run("verify:verify", {
      address,
      constructorArguments: [admin],
    });
  }

  return { registry, address, admin };
}
