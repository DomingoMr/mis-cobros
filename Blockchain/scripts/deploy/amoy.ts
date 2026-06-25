import { deployNotificationEvidenceRegistry } from "./deployNotificationEvidenceRegistry";

async function main() {
  await deployNotificationEvidenceRegistry({
    admin: process.env.ADMIN_ADDRESS,
    verify: process.env.VERIFY === "true",
  });
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
