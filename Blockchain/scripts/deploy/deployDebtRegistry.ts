import { ethers, network, run } from "hardhat";

export interface DeployDebtRegistryOptions {
  admin?: string;
  verify?: boolean;
}

export async function deployDebtRegistry(options: DeployDebtRegistryOptions = {}) {
  const [deployer] = await ethers.getSigners();
  const admin = options.admin ?? deployer.address;

  if (!ethers.isAddress(admin)) {
    throw new Error(`Invalid admin address: ${admin}`);
  }

  const DebtRegistry = await ethers.getContractFactory("DebtRegistry");
  const debtRegistry = await DebtRegistry.deploy(admin);
  await debtRegistry.waitForDeployment();

  const address = await debtRegistry.getAddress();
  console.log(`DebtRegistry deployed to ${address}`);
  console.log(`Network: ${network.name}`);
  console.log(`Admin: ${admin}`);

  if (options.verify) {
    await debtRegistry.deploymentTransaction()?.wait(6);
    await run("verify:verify", {
      address,
      constructorArguments: [admin],
    });
  }

  return { debtRegistry, address, admin };
}
