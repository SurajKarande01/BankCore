package com.bankcore.service.impl;

import com.bankcore.dto.response.MonthlyStatementResponse;
import com.bankcore.dto.response.StatementItemResponse;
import com.bankcore.entity.Account;
import com.bankcore.entity.TransactionRecord;
import com.bankcore.exception.AccountNotFoundException;
import com.bankcore.exception.InvalidTransactionException;
import com.bankcore.repository.AccountRepository;
import com.bankcore.repository.TransactionRepository;
import com.bankcore.service.StatementService;
import com.bankcore.util.PrivacyUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class StatementServiceImpl implements StatementService {

    private static final BigDecimal ZERO_SCALED = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public MonthlyStatementResponse generateMonthlyStatement(String accountNumber, int year, int month) {
        if (accountNumber == null || accountNumber.trim().isEmpty()) {
            throw new InvalidTransactionException("Account number is required");
        }
        if (month < 1 || month > 12) {
            throw new InvalidTransactionException("Month must be between 1 and 12");
        }
        if (year < 2000 || year > 2100) {
            throw new InvalidTransactionException("Year must be a valid calendar year");
        }

        String cleanAccNum = accountNumber.trim();
        Account account = accountRepository.findByAccountNumber(cleanAccNum)
                .orElseThrow(() -> AccountNotFoundException.forAccountNumber(cleanAccNum));

        YearMonth yearMonth = YearMonth.of(year, month);
        LocalDateTime startOfMonth = yearMonth.atDay(1).atStartOfDay();
        LocalDateTime startOfNextMonth = yearMonth.plusMonths(1).atDay(1).atStartOfDay();

        List<TransactionRecord> periodTxns = transactionRepository.findStatementTransactions(
                account.getId(), startOfMonth, startOfNextMonth);

        BigDecimal openingBalance = resolveOpeningBalance(account, periodTxns, startOfMonth, startOfNextMonth);
        BigDecimal totalCredits = ZERO_SCALED;
        BigDecimal totalDebits = ZERO_SCALED;
        List<StatementItemResponse> items = new ArrayList<>();

        for (TransactionRecord txn : periodTxns) {
            boolean isDebit = account.getId().equals(txn.getSourceAccountId());
            String type = isDebit ? "DEBIT" : "CREDIT";
            BigDecimal amount = txn.getAmount().setScale(2, RoundingMode.HALF_UP);
            BigDecimal runningBalance = balanceAfter(txn, account.getId());

            if (isDebit) {
                totalDebits = totalDebits.add(amount);
            } else {
                totalCredits = totalCredits.add(amount);
            }

            items.add(StatementItemResponse.builder()
                    .transactionReference(txn.getTransactionReference())
                    .timestamp(txn.getCreatedAt())
                    .description(txn.getDescription())
                    .type(type)
                    .amount(amount)
                    .runningBalance(
                            runningBalance != null ? runningBalance.setScale(2, RoundingMode.HALF_UP) : ZERO_SCALED)
                    .build());
        }

        BigDecimal closingBalance = openingBalance.add(totalCredits).subtract(totalDebits).setScale(2,
                RoundingMode.HALF_UP);

        log.info("Generated statement for account {} (Month: {}/{}, Txns: {})",
                PrivacyUtils.maskAccountNumber(cleanAccNum), month, year, items.size());

        return MonthlyStatementResponse.builder()
                .accountNumber(account.getAccountNumber())
                .accountHolderName(account.getAccountHolderName())
                .year(year)
                .month(month)
                .openingBalance(openingBalance)
                .totalCredits(totalCredits)
                .totalDebits(totalDebits)
                .closingBalance(closingBalance)
                .transactionCount(items.size())
                .transactions(items)
                .generatedAt(now())
                .build();
    }

    private BigDecimal resolveOpeningBalance(
            Account account,
            List<TransactionRecord> periodTxns,
            LocalDateTime startOfMonth,
            LocalDateTime startOfNextMonth) {
        if (!periodTxns.isEmpty()) {
            BigDecimal beforeFirst = balanceBefore(periodTxns.get(0), account.getId());
            return (beforeFirst != null ? beforeFirst : account.getBalance()).setScale(2, RoundingMode.HALF_UP);
        }

        // Empty month: carry forward balance from the most recent prior transaction if
        // one exists
        List<TransactionRecord> previous = transactionRepository.findLatestTransactionBefore(
                account.getId(), startOfMonth, PageRequest.of(0, 1));
        if (!previous.isEmpty()) {
            BigDecimal prevAfter = balanceAfter(previous.get(0), account.getId());
            if (prevAfter != null) {
                return prevAfter.setScale(2, RoundingMode.HALF_UP);
            }
        }

        // Otherwise check if future transactions exist to reconstruct balance before
        // any activity
        List<TransactionRecord> upcoming = transactionRepository.findEarliestTransactionFrom(
                account.getId(), startOfNextMonth, PageRequest.of(0, 1));
        if (!upcoming.isEmpty()) {
            BigDecimal beforeUpcoming = balanceBefore(upcoming.get(0), account.getId());
            if (beforeUpcoming != null) {
                return beforeUpcoming.setScale(2, RoundingMode.HALF_UP);
            }
        }

        // If account was created after this statement window, its balance during this
        // month was 0.00
        if (account.getCreatedAt() != null && !account.getCreatedAt().isBefore(startOfNextMonth)) {
            return ZERO_SCALED;
        }

        return (account.getBalance() != null ? account.getBalance() : ZERO_SCALED).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal balanceBefore(TransactionRecord txn, Long accountId) {
        if (accountId.equals(txn.getSourceAccountId())) {
            return txn.getSourceBalanceAfter() != null ? txn.getSourceBalanceAfter().add(txn.getAmount()) : null;
        }
        return txn.getDestinationBalanceAfter() != null ? txn.getDestinationBalanceAfter().subtract(txn.getAmount())
                : null;
    }

    private BigDecimal balanceAfter(TransactionRecord txn, Long accountId) {
        return accountId.equals(txn.getSourceAccountId()) ? txn.getSourceBalanceAfter()
                : txn.getDestinationBalanceAfter();
    }

    private LocalDateTime now() {
        return clock != null ? LocalDateTime.now(clock) : LocalDateTime.now();
    }
}
