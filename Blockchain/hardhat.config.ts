import { config as loadEnv } from "dotenv";
import { mkdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { HardhatUserConfig } from "hardhat/config";
import "@nomicfoundation/hardhat-toolbox";
import "solidity-coverage";

loadEnv();

const junitReporting = process.env.HARDHAT_JUNIT === "1";
const junitReportPath = join(__dirname, "reports", "junit.xml");
if (junitReporting) {
  mkdirSync(dirname(junitReportPath), { recursive: true });
}

const {
  HARDHAT_LOCAL_RPC_URL,
  POLYGON_AMOY_RPC_URL,
  POLYGON_MAINNET_RPC_URL,
  DEPLOYER_PRIVATE_KEY,
  POLYGONSCAN_API_KEY,
  REPORT_GAS,
} = process.env;

function accounts(): string[] {
  return DEPLOYER_PRIVATE_KEY ? [DEPLOYER_PRIVATE_KEY] : [];
}

const config: HardhatUserConfig = {
  solidity: {
    version: "0.8.24",
    settings: {
      optimizer: {
        enabled: true,
        runs: 200,
      },
      evmVersion: "paris",
    },
  },
  networks: {
    hardhat: {
      chainId: 31337,
    },
    localhost: {
      url: HARDHAT_LOCAL_RPC_URL ?? "http://127.0.0.1:8545",
      chainId: 31337,
    },
    polygonAmoy: {
      url: POLYGON_AMOY_RPC_URL ?? "",
      accounts: accounts(),
      chainId: 80002,
    },
    polygonMainnet: {
      url: POLYGON_MAINNET_RPC_URL ?? "",
      accounts: accounts(),
      chainId: 137,
    },
  },
  etherscan: {
    apiKey: {
      polygon: POLYGONSCAN_API_KEY ?? "",
      polygonAmoy: POLYGONSCAN_API_KEY ?? "",
    },
  },
  sourcify: {
    enabled: true,
  },
  gasReporter: {
    enabled: REPORT_GAS === "true",
    currency: "USD",
  },
  mocha: {
    timeout: 60_000,
    ...(junitReporting
      ? {
          reporter: "xunit",
          reporterOptions: {
            output: junitReportPath,
            suiteName: "NotificationEvidenceRegistry",
          },
        }
      : {}),
  },
};

export default config;
