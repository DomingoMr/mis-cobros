// SPDX-License-Identifier: MIT
pragma solidity ^0.8.24;

import {AccessControl} from "@openzeppelin/contracts/access/AccessControl.sol";
import {Pausable} from "@openzeppelin/contracts/utils/Pausable.sol";

/// @title NotificationEvidenceRegistry
/// @notice Stores salted case-file commitments keyed by backend-generated opaque record hashes.
/// @dev The contract intentionally stores only opaque identifiers and commitments.
contract NotificationEvidenceRegistry is AccessControl, Pausable {
  bytes32 public constant OPERATOR_ROLE = keccak256("OPERATOR_ROLE");
  bytes32 public constant PAUSER_ROLE = keccak256("PAUSER_ROLE");

  enum RecordStatus {
    None,
    Active,
    Closed,
    Cancelled
  }

  struct CaseFile {
    bytes32 commitment;
    RecordStatus status;
    uint64 version;
    uint64 notificationCount;
    uint64 createdAt;
    uint64 updatedAt;
  }

  mapping(bytes32 recordId => CaseFile caseFile) private _caseFiles;
  mapping(bytes32 recordId => mapping(uint64 notificationId => uint64 timestamp))
    private _notificationTimestamps;

  event CaseFileCreated(
    bytes32 indexed recordId,
    uint64 version,
    bytes32 commitment,
    address indexed operator
  );
  event CaseFileUpdated(
    bytes32 indexed recordId,
    uint64 version,
    bytes32 commitment,
    address indexed operator
  );
  event CaseFileClosed(
    bytes32 indexed recordId,
    uint64 version,
    bytes32 commitment,
    address indexed operator
  );
  event CaseFileCancelled(
    bytes32 indexed recordId,
    uint64 version,
    bytes32 commitment,
    address indexed operator
  );
  event NotificationRegistered(
    bytes32 indexed recordId,
    uint64 indexed notificationId,
    uint64 timestamp,
    address indexed operator
  );

  error InvalidAdmin();
  error InvalidRecordId();
  error InvalidCommitment();
  error RecordAlreadyExists(bytes32 recordId);
  error RecordNotActive(bytes32 recordId);

  constructor(address admin) {
    if (admin == address(0)) revert InvalidAdmin();

    _grantRole(DEFAULT_ADMIN_ROLE, admin);
    _grantRole(OPERATOR_ROLE, admin);
    _grantRole(PAUSER_ROLE, admin);
  }

  /// @notice Creates a new active case-file commitment.
  /// @param recordId Backend-generated UUID encoded or hashed to bytes32.
  /// @param commitment Salted hash/commitment of the off-chain case-file data.
  function createCaseFile(
    bytes32 recordId,
    bytes32 commitment
  ) external onlyRole(OPERATOR_ROLE) whenNotPaused {
    _validateRecordId(recordId);
    _validateCommitment(commitment);

    CaseFile storage caseFile = _caseFiles[recordId];
    if (caseFile.status != RecordStatus.None) revert RecordAlreadyExists(recordId);

    uint64 timestamp = _currentTimestamp();
    caseFile.commitment = commitment;
    caseFile.status = RecordStatus.Active;
    caseFile.version = 1;
    caseFile.notificationCount = 0;
    caseFile.createdAt = timestamp;
    caseFile.updatedAt = timestamp;

    emit CaseFileCreated(recordId, caseFile.version, commitment, msg.sender);
  }

  /// @notice Updates the commitment for an active case file.
  function updateCaseFile(
    bytes32 recordId,
    bytes32 newCommitment
  ) external onlyRole(OPERATOR_ROLE) whenNotPaused {
    _validateCommitment(newCommitment);

    CaseFile storage caseFile = _activeCaseFile(recordId);
    uint64 version = caseFile.version + 1;
    caseFile.commitment = newCommitment;
    caseFile.version = version;
    caseFile.updatedAt = _currentTimestamp();

    emit CaseFileUpdated(recordId, version, newCommitment, msg.sender);
  }

  /// @notice Closes an active case file with its final closing commitment.
  function closeCaseFile(
    bytes32 recordId,
    bytes32 closingCommitment
  ) external onlyRole(OPERATOR_ROLE) whenNotPaused {
    _validateCommitment(closingCommitment);

    CaseFile storage caseFile = _activeCaseFile(recordId);
    uint64 version = caseFile.version + 1;
    caseFile.commitment = closingCommitment;
    caseFile.status = RecordStatus.Closed;
    caseFile.version = version;
    caseFile.updatedAt = _currentTimestamp();

    emit CaseFileClosed(recordId, version, closingCommitment, msg.sender);
  }

  /// @notice Cancels an active case file with its cancellation commitment.
  function cancelCaseFile(
    bytes32 recordId,
    bytes32 cancellationCommitment
  ) external onlyRole(OPERATOR_ROLE) whenNotPaused {
    _validateCommitment(cancellationCommitment);

    CaseFile storage caseFile = _activeCaseFile(recordId);
    uint64 version = caseFile.version + 1;
    caseFile.commitment = cancellationCommitment;
    caseFile.status = RecordStatus.Cancelled;
    caseFile.version = version;
    caseFile.updatedAt = _currentTimestamp();

    emit CaseFileCancelled(recordId, version, cancellationCommitment, msg.sender);
  }

  /// @notice Registers that an off-chain notification has been sent for a case file.
  /// @dev Stores only an incrementing notification ID and the block timestamp.
  function registerNotification(
    bytes32 recordId
  ) external onlyRole(OPERATOR_ROLE) whenNotPaused returns (uint64 notificationId) {
    CaseFile storage caseFile = _activeCaseFile(recordId);
    notificationId = caseFile.notificationCount + 1;
    uint64 timestamp = _currentTimestamp();

    caseFile.notificationCount = notificationId;
    caseFile.updatedAt = timestamp;
    _notificationTimestamps[recordId][notificationId] = timestamp;

    emit NotificationRegistered(recordId, notificationId, timestamp, msg.sender);
  }

  /// @notice Returns the stored commitment metadata for a record ID.
  function getCaseFile(bytes32 recordId) external view returns (CaseFile memory) {
    return _caseFiles[recordId];
  }

  /// @notice Returns the on-chain timestamp for a registered notification.
  function getNotificationTimestamp(
    bytes32 recordId,
    uint64 notificationId
  ) external view returns (uint64) {
    return _notificationTimestamps[recordId][notificationId];
  }

  /// @notice Pauses write operations during incidents or maintenance.
  function pause() external onlyRole(PAUSER_ROLE) {
    _pause();
  }

  /// @notice Resumes write operations after a pause.
  function unpause() external onlyRole(PAUSER_ROLE) {
    _unpause();
  }

  function _activeCaseFile(bytes32 recordId) private view returns (CaseFile storage caseFile) {
    _validateRecordId(recordId);
    caseFile = _caseFiles[recordId];
    if (caseFile.status != RecordStatus.Active) revert RecordNotActive(recordId);
  }

  function _validateRecordId(bytes32 recordId) private pure {
    if (recordId == bytes32(0)) revert InvalidRecordId();
  }

  function _validateCommitment(bytes32 commitment) private pure {
    if (commitment == bytes32(0)) revert InvalidCommitment();
  }

  function _currentTimestamp() private view returns (uint64) {
    return uint64(block.timestamp);
  }
}
