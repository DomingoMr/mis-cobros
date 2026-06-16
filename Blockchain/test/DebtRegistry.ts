import { expect } from "chai";
import { ethers } from "hardhat";
import { time } from "@nomicfoundation/hardhat-network-helpers";
import { DebtRegistry } from "../typechain-types";

describe("DebtRegistry", function () {
  const ZERO_BYTES32 = ethers.ZeroHash;
  const OPERATOR_ROLE = ethers.keccak256(ethers.toUtf8Bytes("OPERATOR_ROLE"));
  const PAUSER_ROLE = ethers.keccak256(ethers.toUtf8Bytes("PAUSER_ROLE"));

  async function fixture() {
    const [admin, operator, pauser, outsider] = await ethers.getSigners();
    const DebtRegistryFactory = await ethers.getContractFactory("DebtRegistry");
    const registry = (await DebtRegistryFactory.deploy(admin.address)) as DebtRegistry;
    await registry.waitForDeployment();

    const debtId = ethers.id("debt:uuid:00000000-0000-4000-8000-000000000001");
    const commitment = ethers.id("commitment:v1");
    const updatedCommitment = ethers.id("commitment:v2");
    const closingCommitment = ethers.id("commitment:closed");
    const cancellationCommitment = ethers.id("commitment:cancelled");

    return {
      admin,
      operator,
      pauser,
      outsider,
      registry,
      debtId,
      commitment,
      updatedCommitment,
      closingCommitment,
      cancellationCommitment,
    };
  }

  describe("deployment", function () {
    it("grants admin, operator and pauser roles to the configured admin", async function () {
      const { admin, registry } = await fixture();

      expect(await registry.hasRole(await registry.DEFAULT_ADMIN_ROLE(), admin.address)).to.equal(
        true,
      );
      expect(await registry.hasRole(OPERATOR_ROLE, admin.address)).to.equal(true);
      expect(await registry.hasRole(PAUSER_ROLE, admin.address)).to.equal(true);
    });

    it("rejects a zero admin", async function () {
      const DebtRegistryFactory = await ethers.getContractFactory("DebtRegistry");

      await expect(DebtRegistryFactory.deploy(ethers.ZeroAddress)).to.be.revertedWithCustomError(
        DebtRegistryFactory,
        "InvalidAdmin",
      );
    });
  });

  describe("createDebt", function () {
    it("creates an active debt and emits a trace event", async function () {
      const { admin, registry, debtId, commitment } = await fixture();
      const nextTimestamp = (await time.latest()) + 1;

      await expect(registry.createDebt(debtId, commitment))
        .to.emit(registry, "DebtCreated")
        .withArgs(debtId, 1, commitment, admin.address);

      const debt = await registry.getDebt(debtId);
      expect(debt.commitment).to.equal(commitment);
      expect(debt.status).to.equal(1);
      expect(debt.version).to.equal(1);
      expect(debt.notificationCount).to.equal(0);
      expect(debt.createdAt).to.equal(nextTimestamp);
      expect(debt.updatedAt).to.equal(nextTimestamp);
    });

    it("rejects duplicate debt IDs", async function () {
      const { registry, debtId, commitment, updatedCommitment } = await fixture();
      await registry.createDebt(debtId, commitment);

      await expect(registry.createDebt(debtId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "DebtAlreadyExists")
        .withArgs(debtId);
    });

    it("rejects zero debt IDs and zero commitments", async function () {
      const { registry, debtId, commitment } = await fixture();

      await expect(registry.createDebt(ZERO_BYTES32, commitment)).to.be.revertedWithCustomError(
        registry,
        "InvalidDebtId",
      );
      await expect(registry.createDebt(debtId, ZERO_BYTES32)).to.be.revertedWithCustomError(
        registry,
        "InvalidCommitment",
      );
    });

    it("requires the operator role", async function () {
      const { outsider, registry, debtId, commitment } = await fixture();

      await expect(registry.connect(outsider).createDebt(debtId, commitment))
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, OPERATOR_ROLE);
    });
  });

  describe("updateDebt", function () {
    it("updates an active debt commitment and version", async function () {
      const { admin, registry, debtId, commitment, updatedCommitment } = await fixture();
      await registry.createDebt(debtId, commitment);
      const nextTimestamp = (await time.latest()) + 1;

      await expect(registry.updateDebt(debtId, updatedCommitment))
        .to.emit(registry, "DebtUpdated")
        .withArgs(debtId, 2, updatedCommitment, admin.address);

      const debt = await registry.getDebt(debtId);
      expect(debt.commitment).to.equal(updatedCommitment);
      expect(debt.status).to.equal(1);
      expect(debt.version).to.equal(2);
      expect(debt.updatedAt).to.equal(nextTimestamp);
      expect(debt.createdAt).to.be.lessThan(debt.updatedAt);
    });

    it("rejects missing, closed, cancelled and zero-commitment updates", async function () {
      const { registry, debtId, commitment, updatedCommitment, closingCommitment } =
        await fixture();
      await expect(registry.updateDebt(debtId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "DebtNotActive")
        .withArgs(debtId);

      await registry.createDebt(debtId, commitment);
      await registry.closeDebt(debtId, closingCommitment);
      await expect(registry.updateDebt(debtId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "DebtNotActive")
        .withArgs(debtId);

      const otherDebtId = ethers.id("other-debt");
      await registry.createDebt(otherDebtId, commitment);
      await registry.cancelDebt(otherDebtId, updatedCommitment);
      await expect(registry.updateDebt(otherDebtId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "DebtNotActive")
        .withArgs(otherDebtId);

      const activeDebtId = ethers.id("active-debt");
      await registry.createDebt(activeDebtId, commitment);
      await expect(registry.updateDebt(activeDebtId, ZERO_BYTES32)).to.be.revertedWithCustomError(
        registry,
        "InvalidCommitment",
      );
    });
  });

  describe("closeDebt", function () {
    it("closes an active debt and freezes it from later lifecycle changes", async function () {
      const { admin, registry, debtId, commitment, closingCommitment, updatedCommitment } =
        await fixture();
      await registry.createDebt(debtId, commitment);

      await expect(registry.closeDebt(debtId, closingCommitment))
        .to.emit(registry, "DebtClosed")
        .withArgs(debtId, 2, closingCommitment, admin.address);

      const debt = await registry.getDebt(debtId);
      expect(debt.commitment).to.equal(closingCommitment);
      expect(debt.status).to.equal(2);
      expect(debt.version).to.equal(2);

      await expect(registry.closeDebt(debtId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "DebtNotActive")
        .withArgs(debtId);
      await expect(registry.cancelDebt(debtId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "DebtNotActive")
        .withArgs(debtId);
    });

    it("rejects zero debt IDs and zero closing commitments", async function () {
      const { registry, debtId, commitment } = await fixture();

      await expect(registry.closeDebt(ZERO_BYTES32, commitment)).to.be.revertedWithCustomError(
        registry,
        "InvalidDebtId",
      );

      await registry.createDebt(debtId, commitment);
      await expect(registry.closeDebt(debtId, ZERO_BYTES32)).to.be.revertedWithCustomError(
        registry,
        "InvalidCommitment",
      );
    });
  });

  describe("cancelDebt", function () {
    it("cancels an active debt and freezes it from later lifecycle changes", async function () {
      const { admin, registry, debtId, commitment, cancellationCommitment, updatedCommitment } =
        await fixture();
      await registry.createDebt(debtId, commitment);

      await expect(registry.cancelDebt(debtId, cancellationCommitment))
        .to.emit(registry, "DebtCancelled")
        .withArgs(debtId, 2, cancellationCommitment, admin.address);

      const debt = await registry.getDebt(debtId);
      expect(debt.commitment).to.equal(cancellationCommitment);
      expect(debt.status).to.equal(3);
      expect(debt.version).to.equal(2);

      await expect(registry.cancelDebt(debtId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "DebtNotActive")
        .withArgs(debtId);
      await expect(registry.closeDebt(debtId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "DebtNotActive")
        .withArgs(debtId);
    });

    it("rejects zero debt IDs and zero cancellation commitments", async function () {
      const { registry, debtId, commitment } = await fixture();

      await expect(registry.cancelDebt(ZERO_BYTES32, commitment)).to.be.revertedWithCustomError(
        registry,
        "InvalidDebtId",
      );

      await registry.createDebt(debtId, commitment);
      await expect(registry.cancelDebt(debtId, ZERO_BYTES32)).to.be.revertedWithCustomError(
        registry,
        "InvalidCommitment",
      );
    });
  });

  describe("registerNotification", function () {
    it("registers debtor notifications with incremental IDs and timestamps", async function () {
      const { admin, registry, debtId, commitment } = await fixture();
      await registry.createDebt(debtId, commitment);

      const firstTimestamp = (await time.latest()) + 1;
      await expect(registry.registerNotification(debtId))
        .to.emit(registry, "DebtNotificationRegistered")
        .withArgs(debtId, 1, firstTimestamp, admin.address);

      const secondTimestamp = (await time.latest()) + 1;
      await expect(registry.registerNotification(debtId))
        .to.emit(registry, "DebtNotificationRegistered")
        .withArgs(debtId, 2, secondTimestamp, admin.address);

      const debt = await registry.getDebt(debtId);
      expect(debt.notificationCount).to.equal(2);
      expect(debt.updatedAt).to.equal(secondTimestamp);
      expect(await registry.getNotificationTimestamp(debtId, 1)).to.equal(firstTimestamp);
      expect(await registry.getNotificationTimestamp(debtId, 2)).to.equal(secondTimestamp);
    });

    it("rejects unknown, closed and cancelled debts", async function () {
      const { registry, debtId, commitment, closingCommitment, cancellationCommitment } =
        await fixture();

      await expect(registry.registerNotification(debtId))
        .to.be.revertedWithCustomError(registry, "DebtNotActive")
        .withArgs(debtId);

      await registry.createDebt(debtId, commitment);
      await registry.closeDebt(debtId, closingCommitment);
      await expect(registry.registerNotification(debtId))
        .to.be.revertedWithCustomError(registry, "DebtNotActive")
        .withArgs(debtId);

      const otherDebtId = ethers.id("cancelled-notification-debt");
      await registry.createDebt(otherDebtId, commitment);
      await registry.cancelDebt(otherDebtId, cancellationCommitment);
      await expect(registry.registerNotification(otherDebtId))
        .to.be.revertedWithCustomError(registry, "DebtNotActive")
        .withArgs(otherDebtId);
    });
  });

  describe("pause controls", function () {
    it("allows pausers to pause and unpause writes", async function () {
      const { admin, pauser, registry, debtId, commitment, updatedCommitment } = await fixture();
      await registry.grantRole(PAUSER_ROLE, pauser.address);
      await registry.createDebt(debtId, commitment);

      await expect(registry.connect(pauser).pause())
        .to.emit(registry, "Paused")
        .withArgs(pauser.address);
      await expect(registry.updateDebt(debtId, updatedCommitment)).to.be.revertedWithCustomError(
        registry,
        "EnforcedPause",
      );
      await expect(
        registry.createDebt(ethers.id("paused-debt"), commitment),
      ).to.be.revertedWithCustomError(registry, "EnforcedPause");
      await expect(registry.closeDebt(debtId, updatedCommitment)).to.be.revertedWithCustomError(
        registry,
        "EnforcedPause",
      );
      await expect(registry.cancelDebt(debtId, updatedCommitment)).to.be.revertedWithCustomError(
        registry,
        "EnforcedPause",
      );
      await expect(registry.registerNotification(debtId)).to.be.revertedWithCustomError(
        registry,
        "EnforcedPause",
      );

      await expect(registry.connect(pauser).unpause())
        .to.emit(registry, "Unpaused")
        .withArgs(pauser.address);
      await expect(registry.updateDebt(debtId, updatedCommitment))
        .to.emit(registry, "DebtUpdated")
        .withArgs(debtId, 2, updatedCommitment, admin.address);
    });

    it("requires the pauser role for pause controls", async function () {
      const { outsider, registry } = await fixture();

      await expect(registry.connect(outsider).pause())
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, PAUSER_ROLE);
      await expect(registry.connect(outsider).unpause())
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, PAUSER_ROLE);
    });
  });

  describe("role delegation", function () {
    it("lets the admin delegate operations to backend and relayer accounts", async function () {
      const { operator, registry, debtId, commitment, updatedCommitment } = await fixture();
      await registry.grantRole(OPERATOR_ROLE, operator.address);

      await registry.connect(operator).createDebt(debtId, commitment);
      await expect(registry.connect(operator).updateDebt(debtId, updatedCommitment))
        .to.emit(registry, "DebtUpdated")
        .withArgs(debtId, 2, updatedCommitment, operator.address);
    });

    it("requires the operator role for every debt lifecycle write", async function () {
      const { outsider, registry, debtId, commitment, updatedCommitment, closingCommitment } =
        await fixture();
      await registry.createDebt(debtId, commitment);

      await expect(registry.connect(outsider).updateDebt(debtId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, OPERATOR_ROLE);
      await expect(registry.connect(outsider).closeDebt(debtId, closingCommitment))
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, OPERATOR_ROLE);
      await expect(registry.connect(outsider).cancelDebt(debtId, closingCommitment))
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, OPERATOR_ROLE);
      await expect(registry.connect(outsider).registerNotification(debtId))
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, OPERATOR_ROLE);
    });
  });

  describe("getDebt", function () {
    it("returns the zero-value struct for unknown debts", async function () {
      const { registry } = await fixture();
      const debt = await registry.getDebt(ethers.id("unknown"));

      expect(debt.commitment).to.equal(ZERO_BYTES32);
      expect(debt.status).to.equal(0);
      expect(debt.version).to.equal(0);
      expect(debt.createdAt).to.equal(0);
      expect(debt.updatedAt).to.equal(0);
    });
  });
});
