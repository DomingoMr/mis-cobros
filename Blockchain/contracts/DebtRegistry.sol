// SPDX-License-Identifier: MIT
pragma solidity ^0.8.24;

import {AccessControl} from "@openzeppelin/contracts/access/AccessControl.sol";
import {Pausable} from "@openzeppelin/contracts/utils/Pausable.sol";

/// @title DebtRegistry
/// @notice Stores salted debt commitments keyed by backend-generated UUID hashes.
/// @dev The contract intentionally stores only opaque identifiers and commitments.
contract DebtRegistry is AccessControl, Pausable {
  bytes32 public constant OPERATOR_ROLE = keccak256("OPERATOR_ROLE");
  bytes32 public constant PAUSER_ROLE = keccak256("PAUSER_ROLE");

  enum DebtStatus {
    None,
    Active,
    Closed,
    Cancelled
  }

  struct Debt {
    bytes32 commitment;
    DebtStatus status;
    uint64 version;
    uint64 notificationCount;
    uint64 createdAt;
    uint64 updatedAt;
  }

  mapping(bytes32 debtId => Debt debt) private _debts;
  mapping(bytes32 debtId => mapping(uint64 notificationId => uint64 timestamp))
    private _notificationTimestamps;

  event DebtCreated(
    bytes32 indexed debtId,
    uint64 version,
    bytes32 commitment,
    address indexed operator
  );
  event DebtUpdated(
    bytes32 indexed debtId,
    uint64 version,
    bytes32 commitment,
    address indexed operator
  );
  event DebtClosed(
    bytes32 indexed debtId,
    uint64 version,
    bytes32 commitment,
    address indexed operator
  );
  event DebtCancelled(
    bytes32 indexed debtId,
    uint64 version,
    bytes32 commitment,
    address indexed operator
  );
  event DebtNotificationRegistered(
    bytes32 indexed debtId,
    uint64 indexed notificationId,
    uint64 timestamp,
    address indexed operator
  );

  error InvalidAdmin();
  error InvalidDebtId();
  error InvalidCommitment();
  error DebtAlreadyExists(bytes32 debtId);
  error DebtNotActive(bytes32 debtId);

  constructor(address admin) {
    if (admin == address(0)) revert InvalidAdmin();

    _grantRole(DEFAULT_ADMIN_ROLE, admin);
    _grantRole(OPERATOR_ROLE, admin);
    _grantRole(PAUSER_ROLE, admin);
  }

  /// @notice Creates a new active debt commitment.
  /// @param debtId Backend-generated UUID encoded or hashed to bytes32.
  /// @param commitment Salted hash/commitment of the off-chain debt data.
  function createDebt(
    bytes32 debtId,
    bytes32 commitment
  ) external onlyRole(OPERATOR_ROLE) whenNotPaused {
    _validateDebtId(debtId);
    _validateCommitment(commitment);

    Debt storage debt = _debts[debtId];
    if (debt.status != DebtStatus.None) revert DebtAlreadyExists(debtId);

    uint64 timestamp = _currentTimestamp();
    debt.commitment = commitment;
    debt.status = DebtStatus.Active;
    debt.version = 1;
    debt.notificationCount = 0;
    debt.createdAt = timestamp;
    debt.updatedAt = timestamp;

    emit DebtCreated(debtId, debt.version, commitment, msg.sender);
  }

  /// @notice Updates the commitment for an active debt.
  function updateDebt(
    bytes32 debtId,
    bytes32 newCommitment
  ) external onlyRole(OPERATOR_ROLE) whenNotPaused {
    _validateCommitment(newCommitment);

    Debt storage debt = _activeDebt(debtId);
    uint64 version = debt.version + 1;
    debt.commitment = newCommitment;
    debt.version = version;
    debt.updatedAt = _currentTimestamp();

    emit DebtUpdated(debtId, version, newCommitment, msg.sender);
  }

  /// @notice Closes an active debt with its final closing commitment.
  function closeDebt(
    bytes32 debtId,
    bytes32 closingCommitment
  ) external onlyRole(OPERATOR_ROLE) whenNotPaused {
    _validateCommitment(closingCommitment);

    Debt storage debt = _activeDebt(debtId);
    uint64 version = debt.version + 1;
    debt.commitment = closingCommitment;
    debt.status = DebtStatus.Closed;
    debt.version = version;
    debt.updatedAt = _currentTimestamp();

    emit DebtClosed(debtId, version, closingCommitment, msg.sender);
  }

  /// @notice Cancels an active debt with its cancellation commitment.
  function cancelDebt(
    bytes32 debtId,
    bytes32 cancellationCommitment
  ) external onlyRole(OPERATOR_ROLE) whenNotPaused {
    _validateCommitment(cancellationCommitment);

    Debt storage debt = _activeDebt(debtId);
    uint64 version = debt.version + 1;
    debt.commitment = cancellationCommitment;
    debt.status = DebtStatus.Cancelled;
    debt.version = version;
    debt.updatedAt = _currentTimestamp();

    emit DebtCancelled(debtId, version, cancellationCommitment, msg.sender);
  }

  /// @notice Registers that an off-chain notification has been sent to the debtor.
  /// @dev Stores only an incrementing notification ID and the block timestamp.
  function registerNotification(
    bytes32 debtId
  ) external onlyRole(OPERATOR_ROLE) whenNotPaused returns (uint64 notificationId) {
    Debt storage debt = _activeDebt(debtId);
    notificationId = debt.notificationCount + 1;
    uint64 timestamp = _currentTimestamp();

    debt.notificationCount = notificationId;
    debt.updatedAt = timestamp;
    _notificationTimestamps[debtId][notificationId] = timestamp;

    emit DebtNotificationRegistered(debtId, notificationId, timestamp, msg.sender);
  }

  /// @notice Returns the stored commitment metadata for a debt ID.
  function getDebt(bytes32 debtId) external view returns (Debt memory) {
    return _debts[debtId];
  }

  /// @notice Returns the on-chain timestamp for a registered notification.
  function getNotificationTimestamp(
    bytes32 debtId,
    uint64 notificationId
  ) external view returns (uint64) {
    return _notificationTimestamps[debtId][notificationId];
  }

  /// @notice Pauses write operations during incidents or maintenance.
  function pause() external onlyRole(PAUSER_ROLE) {
    _pause();
  }

  /// @notice Resumes write operations after a pause.
  function unpause() external onlyRole(PAUSER_ROLE) {
    _unpause();
  }

  function _activeDebt(bytes32 debtId) private view returns (Debt storage debt) {
    _validateDebtId(debtId);
    debt = _debts[debtId];
    if (debt.status != DebtStatus.Active) revert DebtNotActive(debtId);
  }

  function _validateDebtId(bytes32 debtId) private pure {
    if (debtId == bytes32(0)) revert InvalidDebtId();
  }

  function _validateCommitment(bytes32 commitment) private pure {
    if (commitment == bytes32(0)) revert InvalidCommitment();
  }

  function _currentTimestamp() private view returns (uint64) {
    return uint64(block.timestamp);
  }
}
