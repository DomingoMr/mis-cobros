import { deployDebtRegistry } from "./deployDebtRegistry";

async function main() {
  await deployDebtRegistry({
    admin: process.env.ADMIN_ADDRESS,
    verify: process.env.VERIFY === "true",
  });
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
