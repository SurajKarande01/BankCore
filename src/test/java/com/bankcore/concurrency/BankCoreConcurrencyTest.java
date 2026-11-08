package com.bankcore.concurrency;

import com.bankcore.dto.request.CreateAccountRequest;
import com.bankcore.dto.request.FundTransferRequest;
import com.bankcore.dto.response.AccountResponse;
import com.bankcore.entity.enums.AccountType;
import com.bankcore.service.AccountService;
import com.bankcore.service.TransactionService;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Slf4j
class BankCoreConcurrencyTest {

    @Autowired
    private AccountService accountService;

    @Autowired
    private TransactionService transactionService;

    @Test
    @DisplayName("Simulate 10 concurrent transfers from Account A to Account B to prove pessimistic locking prevents lost updates")
    void testConcurrentTransfersWithoutLostUpdates() throws InterruptedException {
        // Create Sender Account with 1000.00
        AccountResponse sender = accountService.createAccount(CreateAccountRequest.builder()
                .accountHolderName("Sender Stress Test")
                .email("sender_stress@bankcore.com")
                .phoneNumber("+919999000001")
                .accountType(AccountType.SAVINGS)
                .initialDeposit(new BigDecimal("1000.00"))
                .createdBy("stress_test")
                .build());

        // Create Receiver Account with 0.00
        AccountResponse receiver = accountService.createAccount(CreateAccountRequest.builder()
                .accountHolderName("Receiver Stress Test")
                .email("receiver_stress@bankcore.com")
                .phoneNumber("+919999000002")
                .accountType(AccountType.SAVINGS)
                .initialDeposit(BigDecimal.ZERO)
                .createdBy("stress_test")
                .build());

        int numberOfThreads = 10;
        BigDecimal transferAmount = new BigDecimal("50.00"); // 10 * 50 = 500 total transferred

        ExecutorService executor = Executors.newFixedThreadPool(numberOfThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch finishLatch = new CountDownLatch(numberOfThreads);

        AtomicInteger successfulTransfers = new AtomicInteger(0);
        AtomicInteger failedTransfers = new AtomicInteger(0);

        for (int i = 0; i < numberOfThreads; i++) {
            final int threadIndex = i;
            executor.submit(() -> {
                try {
                    // Wait until all threads are queued up and release simultaneously
                    startLatch.await();

                    transactionService.transferFunds(FundTransferRequest.builder()
                            .sourceAccountNumber(sender.getAccountNumber())
                            .destinationAccountNumber(receiver.getAccountNumber())
                            .amount(transferAmount)
                            .description("Concurrent Transfer Thread #" + threadIndex)
                            .initiatedBy("worker_thread_" + threadIndex)
                            .build());

                    successfulTransfers.incrementAndGet();
                } catch (Exception e) {
                    log.error("Concurrent transfer thread {} failed", threadIndex, e);
                    failedTransfers.incrementAndGet();
                } finally {
                    finishLatch.countDown();
                }
            });
        }

        try {
            // Fire all 10 threads at the exact same instant
            startLatch.countDown();
            boolean completed = finishLatch.await(30, TimeUnit.SECONDS);
            assertTrue(completed, "All concurrent transfer threads must complete within timeout");
            assertEquals(10, successfulTransfers.get(), "All 10 transfers should succeed with sufficient balance");
            assertEquals(0, failedTransfers.get(), "No transfers should fail or throw unexpected exceptions");

            // Verify mathematical balances after concurrency
            AccountResponse updatedSender = accountService.getAccountByNumber(sender.getAccountNumber());
            AccountResponse updatedReceiver = accountService.getAccountByNumber(receiver.getAccountNumber());

            // Sender started with 1000, 10 * 50 = 500 transferred => 500 remaining
            assertEquals(new BigDecimal("500.00"), updatedSender.getBalance(),
                    "Sender balance must exactly equal 500.00 with zero lost updates");

            // Receiver started with 0, received 500 => 500 total
            assertEquals(new BigDecimal("500.00"), updatedReceiver.getBalance(),
                    "Receiver balance must exactly equal 500.00 with zero lost updates");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("Simulate simultaneous bidirectional transfers (A->B and B->A) to prove deadlock prevention")
    void testBidirectionalConcurrentTransfersWithoutDeadlock() throws InterruptedException {
        AccountResponse accountA = accountService.createAccount(CreateAccountRequest.builder()
                .accountHolderName("Bidirectional A")
                .email("bidir_a@bankcore.com")
                .phoneNumber("+919999000011")
                .accountType(AccountType.SAVINGS)
                .initialDeposit(new BigDecimal("1000.00"))
                .createdBy("deadlock_test")
                .build());

        AccountResponse accountB = accountService.createAccount(CreateAccountRequest.builder()
                .accountHolderName("Bidirectional B")
                .email("bidir_b@bankcore.com")
                .phoneNumber("+919999000012")
                .accountType(AccountType.SAVINGS)
                .initialDeposit(new BigDecimal("1000.00"))
                .createdBy("deadlock_test")
                .build());

        int pairs = 10;
        int totalThreads = pairs * 2;
        ExecutorService executor = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch finishLatch = new CountDownLatch(totalThreads);

        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures = new AtomicInteger(0);

        for (int i = 0; i < pairs; i++) {
            final int idx = i;
            // A -> B (30.00 each => 300.00 total)
            executor.submit(() -> {
                try {
                    startLatch.await();
                    transactionService.transferFunds(FundTransferRequest.builder()
                            .sourceAccountNumber(accountA.getAccountNumber())
                            .destinationAccountNumber(accountB.getAccountNumber())
                            .amount(new BigDecimal("30.00"))
                            .description("A->B #" + idx)
                            .initiatedBy("worker_ab_" + idx)
                            .build());
                    successes.incrementAndGet();
                } catch (Exception e) {
                    log.error("Bidirectional A->B {} failed", idx, e);
                    failures.incrementAndGet();
                } finally {
                    finishLatch.countDown();
                }
            });

            // B -> A (20.00 each => 200.00 total)
            executor.submit(() -> {
                try {
                    startLatch.await();
                    transactionService.transferFunds(FundTransferRequest.builder()
                            .sourceAccountNumber(accountB.getAccountNumber())
                            .destinationAccountNumber(accountA.getAccountNumber())
                            .amount(new BigDecimal("20.00"))
                            .description("B->A #" + idx)
                            .initiatedBy("worker_ba_" + idx)
                            .build());
                    successes.incrementAndGet();
                } catch (Exception e) {
                    log.error("Bidirectional B->A {} failed", idx, e);
                    failures.incrementAndGet();
                } finally {
                    finishLatch.countDown();
                }
            });
        }

        try {
            startLatch.countDown();
            boolean completed = finishLatch.await(30, TimeUnit.SECONDS);
            assertTrue(completed, "Bidirectional transfers must complete without deadlock");
            assertEquals(totalThreads, successes.get(), "All 20 bidirectional transfers must succeed");
            assertEquals(0, failures.get(), "Zero transfers should fail");

            AccountResponse updatedA = accountService.getAccountByNumber(accountA.getAccountNumber());
            AccountResponse updatedB = accountService.getAccountByNumber(accountB.getAccountNumber());

            // A: 1000 - 300 + 200 = 900.00; B: 1000 + 300 - 200 = 1100.00
            assertEquals(new BigDecimal("900.00"), updatedA.getBalance());
            assertEquals(new BigDecimal("1100.00"), updatedB.getBalance());
        } finally {
            executor.shutdownNow();
        }
    }
}
