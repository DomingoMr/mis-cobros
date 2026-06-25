import { expect } from "chai";
import { ethers } from "hardhat";
import { time } from "@nomicfoundation/hardhat-network-helpers";
import { NotificationEvidenceRegistry } from "../typechain-types";

describe("NotificationEvidenceRegistry", function () {
  const ZERO_BYTES32 = ethers.ZeroHash;
  const OPERATOR_ROLE = ethers.keccak256(ethers.toUtf8Bytes("OPERATOR_ROLE"));
  const PAUSER_ROLE = ethers.keccak256(ethers.toUtf8Bytes("PAUSER_ROLE"));

  async function fixture() {
    const [admin, operator, pauser, outsider] = await ethers.getSigners();
    const NotificationEvidenceRegistryFactory = await ethers.getContractFactory(
      "NotificationEvidenceRegistry",
    );
    const registry = (await NotificationEvidenceRegistryFactory.deploy(
      admin.address,
    )) as NotificationEvidenceRegistry;
    await registry.waitForDeployment();

    const recordId = ethers.id("case-file:00000000-0000-4000-8000-000000000001");
    const commitment = ethers.id("case-file-commitment:v1");
    const updatedCommitment = ethers.id("case-file-commitment:v2");
    const closingCommitment = ethers.id("case-file-commitment:closed");
    const cancellationCommitment = ethers.id("case-file-commitment:cancelled");

    return {
      admin,
      operator,
      pauser,
      outsider,
      registry,
      recordId,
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
      const NotificationEvidenceRegistryFactory = await ethers.getContractFactory(
        "NotificationEvidenceRegistry",
      );

      await expect(
        NotificationEvidenceRegistryFactory.deploy(ethers.ZeroAddress),
      ).to.be.revertedWithCustomError(NotificationEvidenceRegistryFactory, "InvalidAdmin");
    });
  });

  describe("createCaseFile", function () {
    it("creates an active case file and emits a trace event", async function () {
      const { admin, registry, recordId, commitment } = await fixture();
      const nextTimestamp = (await time.latest()) + 1;

      await expect(registry.createCaseFile(recordId, commitment))
        .to.emit(registry, "CaseFileCreated")
        .withArgs(recordId, 1, commitment, admin.address);

      const caseFile = await registry.getCaseFile(recordId);
      expect(caseFile.commitment).to.equal(commitment);
      expect(caseFile.status).to.equal(1n);
      expect(caseFile.version).to.equal(1n);
      expect(caseFile.notificationCount).to.equal(0n);
      expect(caseFile.createdAt).to.equal(BigInt(nextTimestamp));
      expect(caseFile.updatedAt).to.equal(BigInt(nextTimestamp));
    });

    it("rejects duplicate record IDs", async function () {
      const { registry, recordId, commitment, updatedCommitment } = await fixture();
      await registry.createCaseFile(recordId, commitment);

      await expect(registry.createCaseFile(recordId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "RecordAlreadyExists")
        .withArgs(recordId);
    });

    it("rejects zero record IDs and zero commitments", async function () {
      const { registry, recordId, commitment } = await fixture();

      await expect(registry.createCaseFile(ZERO_BYTES32, commitment)).to.be.revertedWithCustomError(
        registry,
        "InvalidRecordId",
      );
      await expect(registry.createCaseFile(recordId, ZERO_BYTES32)).to.be.revertedWithCustomError(
        registry,
        "InvalidCommitment",
      );
    });

    it("requires the operator role", async function () {
      const { outsider, registry, recordId, commitment } = await fixture();

      await expect(registry.connect(outsider).createCaseFile(recordId, commitment))
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, OPERATOR_ROLE);
    });
  });

  describe("updateCaseFile", function () {
    it("updates an active case file commitment and version", async function () {
      const { admin, registry, recordId, commitment, updatedCommitment } = await fixture();
      await registry.createCaseFile(recordId, commitment);
      const nextTimestamp = (await time.latest()) + 1;

      await expect(registry.updateCaseFile(recordId, updatedCommitment))
        .to.emit(registry, "CaseFileUpdated")
        .withArgs(recordId, 2, updatedCommitment, admin.address);

      const caseFile = await registry.getCaseFile(recordId);
      expect(caseFile.commitment).to.equal(updatedCommitment);
      expect(caseFile.status).to.equal(1n);
      expect(caseFile.version).to.equal(2n);
      expect(caseFile.updatedAt).to.equal(BigInt(nextTimestamp));
      expect(caseFile.createdAt).to.be.lessThan(caseFile.updatedAt);
    });

    it("rejects missing, closed, cancelled and zero-commitment updates", async function () {
      const { registry, recordId, commitment, updatedCommitment, closingCommitment } =
        await fixture();
      await expect(registry.updateCaseFile(recordId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "RecordNotActive")
        .withArgs(recordId);

      await registry.createCaseFile(recordId, commitment);
      await registry.closeCaseFile(recordId, closingCommitment);
      await expect(registry.updateCaseFile(recordId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "RecordNotActive")
        .withArgs(recordId);

      const otherRecordId = ethers.id("case-file:cancelled");
      await registry.createCaseFile(otherRecordId, commitment);
      await registry.cancelCaseFile(otherRecordId, updatedCommitment);
      await expect(registry.updateCaseFile(otherRecordId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "RecordNotActive")
        .withArgs(otherRecordId);

      const activeRecordId = ethers.id("case-file:active");
      await registry.createCaseFile(activeRecordId, commitment);
      await expect(
        registry.updateCaseFile(activeRecordId, ZERO_BYTES32),
      ).to.be.revertedWithCustomError(registry, "InvalidCommitment");
    });
  });

  describe("closeCaseFile", function () {
    it("closes an active case file and freezes it from later lifecycle changes", async function () {
      const { admin, registry, recordId, commitment, closingCommitment, updatedCommitment } =
        await fixture();
      await registry.createCaseFile(recordId, commitment);

      await expect(registry.closeCaseFile(recordId, closingCommitment))
        .to.emit(registry, "CaseFileClosed")
        .withArgs(recordId, 2, closingCommitment, admin.address);

      const caseFile = await registry.getCaseFile(recordId);
      expect(caseFile.commitment).to.equal(closingCommitment);
      expect(caseFile.status).to.equal(2n);
      expect(caseFile.version).to.equal(2n);

      await expect(registry.closeCaseFile(recordId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "RecordNotActive")
        .withArgs(recordId);
      await expect(registry.cancelCaseFile(recordId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "RecordNotActive")
        .withArgs(recordId);
    });

    it("rejects zero record IDs and zero closing commitments", async function () {
      const { registry, recordId, commitment } = await fixture();

      await expect(registry.closeCaseFile(ZERO_BYTES32, commitment)).to.be.revertedWithCustomError(
        registry,
        "InvalidRecordId",
      );

      await registry.createCaseFile(recordId, commitment);
      await expect(registry.closeCaseFile(recordId, ZERO_BYTES32)).to.be.revertedWithCustomError(
        registry,
        "InvalidCommitment",
      );
    });
  });

  describe("cancelCaseFile", function () {
    it("cancels an active case file and freezes it from later lifecycle changes", async function () {
      const { admin, registry, recordId, commitment, cancellationCommitment, updatedCommitment } =
        await fixture();
      await registry.createCaseFile(recordId, commitment);

      await expect(registry.cancelCaseFile(recordId, cancellationCommitment))
        .to.emit(registry, "CaseFileCancelled")
        .withArgs(recordId, 2, cancellationCommitment, admin.address);

      const caseFile = await registry.getCaseFile(recordId);
      expect(caseFile.commitment).to.equal(cancellationCommitment);
      expect(caseFile.status).to.equal(3n);
      expect(caseFile.version).to.equal(2n);

      await expect(registry.cancelCaseFile(recordId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "RecordNotActive")
        .withArgs(recordId);
      await expect(registry.closeCaseFile(recordId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "RecordNotActive")
        .withArgs(recordId);
    });

    it("rejects zero record IDs and zero cancellation commitments", async function () {
      const { registry, recordId, commitment } = await fixture();

      await expect(registry.cancelCaseFile(ZERO_BYTES32, commitment)).to.be.revertedWithCustomError(
        registry,
        "InvalidRecordId",
      );

      await registry.createCaseFile(recordId, commitment);
      await expect(registry.cancelCaseFile(recordId, ZERO_BYTES32)).to.be.revertedWithCustomError(
        registry,
        "InvalidCommitment",
      );
    });
  });

  describe("registerNotification", function () {
    it("registers notifications with incremental IDs and timestamps", async function () {
      const { admin, registry, recordId, commitment } = await fixture();
      await registry.createCaseFile(recordId, commitment);

      const firstTimestamp = (await time.latest()) + 1;
      await expect(registry.registerNotification(recordId))
        .to.emit(registry, "NotificationRegistered")
        .withArgs(recordId, 1, firstTimestamp, admin.address);

      const secondTimestamp = (await time.latest()) + 1;
      await expect(registry.registerNotification(recordId))
        .to.emit(registry, "NotificationRegistered")
        .withArgs(recordId, 2, secondTimestamp, admin.address);

      const caseFile = await registry.getCaseFile(recordId);
      expect(caseFile.notificationCount).to.equal(2n);
      expect(caseFile.updatedAt).to.equal(BigInt(secondTimestamp));
      expect(await registry.getNotificationTimestamp(recordId, 1)).to.equal(
        BigInt(firstTimestamp),
      );
      expect(await registry.getNotificationTimestamp(recordId, 2)).to.equal(
        BigInt(secondTimestamp),
      );
    });

    it("rejects unknown, closed and cancelled records", async function () {
      const { registry, recordId, commitment, closingCommitment, cancellationCommitment } =
        await fixture();

      await expect(registry.registerNotification(recordId))
        .to.be.revertedWithCustomError(registry, "RecordNotActive")
        .withArgs(recordId);

      await registry.createCaseFile(recordId, commitment);
      await registry.closeCaseFile(recordId, closingCommitment);
      await expect(registry.registerNotification(recordId))
        .to.be.revertedWithCustomError(registry, "RecordNotActive")
        .withArgs(recordId);

      const otherRecordId = ethers.id("case-file:cancelled-notification");
      await registry.createCaseFile(otherRecordId, commitment);
      await registry.cancelCaseFile(otherRecordId, cancellationCommitment);
      await expect(registry.registerNotification(otherRecordId))
        .to.be.revertedWithCustomError(registry, "RecordNotActive")
        .withArgs(otherRecordId);
    });
  });

  describe("pause controls", function () {
    it("allows pausers to pause and unpause writes", async function () {
      const { admin, pauser, registry, recordId, commitment, updatedCommitment } = await fixture();
      await registry.grantRole(PAUSER_ROLE, pauser.address);
      await registry.createCaseFile(recordId, commitment);

      await expect(registry.connect(pauser).pause())
        .to.emit(registry, "Paused")
        .withArgs(pauser.address);
      await expect(registry.updateCaseFile(recordId, updatedCommitment)).to.be.revertedWithCustomError(
        registry,
        "EnforcedPause",
      );
      await expect(
        registry.createCaseFile(ethers.id("case-file:paused"), commitment),
      ).to.be.revertedWithCustomError(registry, "EnforcedPause");
      await expect(registry.closeCaseFile(recordId, updatedCommitment)).to.be.revertedWithCustomError(
        registry,
        "EnforcedPause",
      );
      await expect(
        registry.cancelCaseFile(recordId, updatedCommitment),
      ).to.be.revertedWithCustomError(registry, "EnforcedPause");
      await expect(registry.registerNotification(recordId)).to.be.revertedWithCustomError(
        registry,
        "EnforcedPause",
      );

      await expect(registry.connect(pauser).unpause())
        .to.emit(registry, "Unpaused")
        .withArgs(pauser.address);
      await expect(registry.updateCaseFile(recordId, updatedCommitment))
        .to.emit(registry, "CaseFileUpdated")
        .withArgs(recordId, 2, updatedCommitment, admin.address);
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
      const { operator, registry, recordId, commitment, updatedCommitment } = await fixture();
      await registry.grantRole(OPERATOR_ROLE, operator.address);

      await registry.connect(operator).createCaseFile(recordId, commitment);
      await expect(registry.connect(operator).updateCaseFile(recordId, updatedCommitment))
        .to.emit(registry, "CaseFileUpdated")
        .withArgs(recordId, 2, updatedCommitment, operator.address);
    });

    it("requires the operator role for every case-file write", async function () {
      const { outsider, registry, recordId, commitment, updatedCommitment, closingCommitment } =
        await fixture();
      await registry.createCaseFile(recordId, commitment);

      await expect(registry.connect(outsider).updateCaseFile(recordId, updatedCommitment))
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, OPERATOR_ROLE);
      await expect(registry.connect(outsider).closeCaseFile(recordId, closingCommitment))
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, OPERATOR_ROLE);
      await expect(registry.connect(outsider).cancelCaseFile(recordId, closingCommitment))
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, OPERATOR_ROLE);
      await expect(registry.connect(outsider).registerNotification(recordId))
        .to.be.revertedWithCustomError(registry, "AccessControlUnauthorizedAccount")
        .withArgs(outsider.address, OPERATOR_ROLE);
    });
  });

  describe("getCaseFile", function () {
    it("returns the zero-value struct for unknown records", async function () {
      const { registry } = await fixture();
      const caseFile = await registry.getCaseFile(ethers.id("case-file:unknown"));

      expect(caseFile.commitment).to.equal(ZERO_BYTES32);
      expect(caseFile.status).to.equal(0n);
      expect(caseFile.version).to.equal(0n);
      expect(caseFile.createdAt).to.equal(0n);
      expect(caseFile.updatedAt).to.equal(0n);
    });
  });
});
