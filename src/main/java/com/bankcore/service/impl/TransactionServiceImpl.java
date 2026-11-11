package com.bankcore.service.impl;

import com.bankcore.dto.request.DepositRequest;
import com.bankcore.dto.request.FundTransferRequest;
import com.bankcore.dto.request.WithdrawRequest;
import com.bankcore.dto.response.TransactionResponse;
import com.bankcore.entity.Account;
import com.bankcore.entity.TransactionRecord;
import com.bankcore.entity.enums.AccountStatus;
import com.bankcore.entity.enums.TransactionStatus;
import com.bankcore.entity.enums.TransactionType;
import com.bankcore.exception.AccountInactiveException;
import com.bankcore.exception.AccountNotFoundException;
import com.bankcore.exception.InvalidTransactionException;
import com.bankcore.exception.TransactionNotFoundException;
import com.bankcore.repository.AccountRepository;
import com.bankcore.repository.TransactionRepository;
import com.bankcore.service.AuditService;
import com.bankcore.service.TransactionService;
import com.bankcore.util.PrivacyUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class TransactionServiceImpl implements TransactionService {

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final AuditService auditService;
    private final Clock clock;

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public TransactionResponse transferFunds(FundTransferRequest request) {
        if (request == null) {
            throw new InvalidTransactionException("Transfer request cannot be null");
        }
        if (request.getSourceAccountNumber() == null || request.getDestinationAccountNumber() == null) {
            throw new InvalidTransactionException("Source and destination account numbers are required");
        }

        String sourceAccNum = request.getSourceAccountNumber().trim();
        String destAccNum = request.getDestinationAccountNumber().trim();
        if (sourceAccNum.isEmpty() || destAccNum.isEmpty()) {
            throw new InvalidTransactionException("Source and destination account numbers are required");
        }
        if (sourceAccNum.equalsIgnoreCase(destAccNum)) {
            throw new InvalidTransactionException("Source and destination accounts cannot be identical");
        }

        BigDecimal amount = normalizePositiveAmount(request.getAmount(), "Transfer amount");

        Long sourceId = accountRepository.findIdByAccountNumber(sourceAccNum)
                .orElseThrow(() -> AccountNotFoundException.forAccountNumber(sourceAccNum));
        Long destId = accountRepository.findIdByAccountNumber(destAccNum)
                .orElseThrow(() -> AccountNotFoundException.forAccountNumber(destAccNum));

        // Always lock lower ID first to prevent deadlocks across concurrent transfers
        Long firstLockId = Math.min(sourceId, destId);
        Long secondLockId = Math.max(sourceId, destId);

        Account firstLocked = accountRepository.findByIdForUpdate(firstLockId)
                .orElseThrow(() -> AccountNotFoundException.forId(firstLockId));
        Account secondLocked = accountRepository.findByIdForUpdate(secondLockId)
                .orElseThrow(() -> AccountNotFoundException.forId(secondLockId));

        Account sourceAccount = sourceId.equals(firstLockId) ? firstLocked : secondLocked;
        Account destAccount = destId.equals(firstLockId) ? firstLocked : secondLocked;

        if (sourceAccount.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountInactiveException("Source account " + sourceAccNum + " is not ACTIVE. Current status: " + sourceAccount.getStatus());
        }
        if (destAccount.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountInactiveException("Destination account " + destAccNum + " is not ACTIVE. Current status: " + destAccount.getStatus());
        }

        sourceAccount.debit(amount);
        destAccount.credit(amount);

        accountRepository.save(sourceAccount);
        accountRepository.save(destAccount);

        String txnRef = generateTransactionReference();
        String initiatedBy = resolveText(request.getInitiatedBy(), "SYSTEM");
        String description = resolveText(request.getDescription(), "Fund Transfer");

        TransactionRecord txnRecord = TransactionRecord.builder()
                .transactionReference(txnRef)
                .sourceAccountId(sourceAccount.getId())
                .sourceAccountNumber(sourceAccount.getAccountNumber())
                .destinationAccountId(destAccount.getId())
                .destinationAccountNumber(destAccount.getAccountNumber())
                .amount(amount)
                .transactionType(TransactionType.TRANSFER)
                .status(TransactionStatus.SUCCESS)
                .description(description)
                .initiatedBy(initiatedBy)
                .sourceBalanceAfter(sourceAccount.getBalance())
                .destinationBalanceAfter(destAccount.getBalance())
                .createdAt(now())
                .build();

        TransactionRecord savedTxn = transactionRepository.save(txnRecord);

        auditService.log(
                "TRANSACTION",
                savedTxn.getId(),
                "FUND_TRANSFER",
                initiatedBy,
                String.format("Transferred %s from %s to %s. TxnRef: %s",
                        amount, PrivacyUtils.maskAccountNumber(sourceAccNum), PrivacyUtils.maskAccountNumber(destAccNum), txnRef),
                "SUCCESS",
                "127.0.0.1"
        );

        log.info("Successfully transferred funds from {} to {} [Ref: {}]",
                PrivacyUtils.maskAccountNumber(sourceAccNum),
                PrivacyUtils.maskAccountNumber(destAccNum),
                txnRef);
        return TransactionResponse.fromEntity(savedTxn);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public TransactionResponse deposit(DepositRequest request) {
        if (request == null || request.getAccountNumber() == null || request.getAccountNumber().trim().isEmpty()) {
            throw new InvalidTransactionException("Account number is required for deposit");
        }

        String accNum = request.getAccountNumber().trim();
        BigDecimal amount = normalizePositiveAmount(request.getAmount(), "Deposit amount");

        Account account = accountRepository.findByAccountNumberForUpdate(accNum)
                .orElseThrow(() -> AccountNotFoundException.forAccountNumber(accNum));

        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountInactiveException("Account " + accNum + " is not ACTIVE");
        }

        account.credit(amount);
        accountRepository.save(account);

        String txnRef = generateTransactionReference();
        String initiatedBy = resolveText(request.getInitiatedBy(), "TELLER");
        String description = resolveText(request.getDescription(), "Cash Deposit");

        TransactionRecord txnRecord = TransactionRecord.builder()
                .transactionReference(txnRef)
                .destinationAccountId(account.getId())
                .destinationAccountNumber(account.getAccountNumber())
                .amount(amount)
                .transactionType(TransactionType.DEPOSIT)
                .status(TransactionStatus.SUCCESS)
                .description(description)
                .initiatedBy(initiatedBy)
                .destinationBalanceAfter(account.getBalance())
                .createdAt(now())
                .build();

        TransactionRecord savedTxn = transactionRepository.save(txnRecord);

        auditService.log(
                "TRANSACTION",
                savedTxn.getId(),
                "DEPOSIT",
                initiatedBy,
                String.format("Deposited %s into %s. TxnRef: %s",
                        amount, PrivacyUtils.maskAccountNumber(accNum), txnRef),
                "SUCCESS",
                "127.0.0.1"
        );

        return TransactionResponse.fromEntity(savedTxn);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public TransactionResponse withdraw(WithdrawRequest request) {
        if (request == null || request.getAccountNumber() == null || request.getAccountNumber().trim().isEmpty()) {
            throw new InvalidTransactionException("Account number is required for withdrawal");
        }

        String accNum = request.getAccountNumber().trim();
        BigDecimal amount = normalizePositiveAmount(request.getAmount(), "Withdrawal amount");

        Account account = accountRepository.findByAccountNumberForUpdate(accNum)
                .orElseThrow(() -> AccountNotFoundException.forAccountNumber(accNum));

        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountInactiveException("Account " + accNum + " is not ACTIVE");
        }

        account.debit(amount);
        accountRepository.save(account);

        String txnRef = generateTransactionReference();
        String initiatedBy = resolveText(request.getInitiatedBy(), "ATM");
        String description = resolveText(request.getDescription(), "Cash Withdrawal");

        TransactionRecord txnRecord = TransactionRecord.builder()
                .transactionReference(txnRef)
                .sourceAccountId(account.getId())
                .sourceAccountNumber(account.getAccountNumber())
                .amount(amount)
                .transactionType(TransactionType.WITHDRAWAL)
                .status(TransactionStatus.SUCCESS)
                .description(description)
                .initiatedBy(initiatedBy)
                .sourceBalanceAfter(account.getBalance())
                .createdAt(now())
                .build();

        TransactionRecord savedTxn = transactionRepository.save(txnRecord);

        auditService.log(
                "TRANSACTION",
                savedTxn.getId(),
                "WITHDRAWAL",
                initiatedBy,
                String.format("Withdrew %s from %s. TxnRef: %s",
                        amount, PrivacyUtils.maskAccountNumber(accNum), txnRef),
                "SUCCESS",
                "127.0.0.1"
        );

        return TransactionResponse.fromEntity(savedTxn);
    }

    @Override
    @Transactional(readOnly = true)
    public TransactionResponse getTransactionByReference(String transactionReference) {
        if (transactionReference == null || transactionReference.trim().isEmpty()) {
            throw new InvalidTransactionException("Transaction reference is required");
        }
        String cleanRef = transactionReference.trim();
        TransactionRecord txn = transactionRepository.findByTransactionReference(cleanRef)
                .orElseThrow(() -> TransactionNotFoundException.forReference(cleanRef));
        return TransactionResponse.fromEntity(txn);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TransactionResponse> getRecentTransactions(String accountNumber) {
        if (accountNumber == null || accountNumber.trim().isEmpty()) {
            throw new InvalidTransactionException("Account number is required");
        }
        String cleanAccNum = accountNumber.trim();
        Account account = accountRepository.findByAccountNumber(cleanAccNum)
                .orElseThrow(() -> AccountNotFoundException.forAccountNumber(cleanAccNum));

        return transactionRepository.findRecentTransactions(account.getId(), PageRequest.of(0, 100))
                .stream()
                .map(TransactionResponse::fromEntity)
                .toList();
    }

    private BigDecimal normalizePositiveAmount(BigDecimal rawAmount, String label) {
        if (rawAmount == null || rawAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidTransactionException(label + " must be strictly greater than zero");
        }
        BigDecimal scaled = rawAmount.setScale(2, RoundingMode.HALF_UP);
        if (scaled.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidTransactionException(label + " must be at least 0.01");
        }
        return scaled;
    }

    private String generateTransactionReference() {
        return "TXN-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    }

    private String resolveText(String value, String fallback) {
        return (value != null && !value.trim().isEmpty()) ? value.trim() : fallback;
    }

    private LocalDateTime now() {
        return clock != null ? LocalDateTime.now(clock) : LocalDateTime.now();
    }
}
