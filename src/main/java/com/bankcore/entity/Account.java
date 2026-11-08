package com.bankcore.entity;

import com.bankcore.entity.enums.AccountStatus;
import com.bankcore.entity.enums.AccountType;
import com.bankcore.exception.InsufficientBalanceException;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "accounts",
    indexes = {
        @Index(name = "idx_account_number", columnList = "account_number", unique = true),
        @Index(name = "idx_account_email", columnList = "email")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String accountNumber;

    @Column(nullable = false, length = 100)
    private String accountHolderName;

    @Column(nullable = false, unique = true, length = 120)
    private String email;

    @Column(nullable = false, length = 20)
    private String phoneNumber;

    @Builder.Default
    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountType accountType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountStatus status;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.updatedAt == null) {
            this.updatedAt = this.createdAt;
        }
        if (this.status == null) {
            this.status = AccountStatus.ACTIVE;
        }
        this.balance = (this.balance == null ? BigDecimal.ZERO : this.balance).setScale(2, RoundingMode.HALF_UP);
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
        if (this.balance != null) {
            this.balance = this.balance.setScale(2, RoundingMode.HALF_UP);
        }
    }

    // Deduct funds and verify sufficient balance
    public void debit(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Debit amount must be strictly positive");
        }
        BigDecimal normalizedAmount = amount.setScale(2, RoundingMode.HALF_UP);
        if (normalizedAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Debit amount must be at least 0.01");
        }
        BigDecimal currentBalance = (this.balance == null ? BigDecimal.ZERO : this.balance).setScale(2, RoundingMode.HALF_UP);
        if (currentBalance.compareTo(normalizedAmount) < 0) {
            throw new InsufficientBalanceException(
                String.format("Account %s has insufficient funds. Current balance: %s, requested debit: %s",
                    this.accountNumber, currentBalance, normalizedAmount)
            );
        }
        this.balance = currentBalance.subtract(normalizedAmount).setScale(2, RoundingMode.HALF_UP);
    }

    // Add funds to balance
    public void credit(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Credit amount must be strictly positive");
        }
        BigDecimal normalizedAmount = amount.setScale(2, RoundingMode.HALF_UP);
        if (normalizedAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Credit amount must be at least 0.01");
        }
        BigDecimal currentBalance = (this.balance == null ? BigDecimal.ZERO : this.balance).setScale(2, RoundingMode.HALF_UP);
        this.balance = currentBalance.add(normalizedAmount).setScale(2, RoundingMode.HALF_UP);
    }
}
