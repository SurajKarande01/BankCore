package com.bankcore.exception;

public class TransactionNotFoundException extends BankCoreException {
    public TransactionNotFoundException(String message) {
        super(message);
    }

    public static TransactionNotFoundException forReference(String reference) {
        return new TransactionNotFoundException("Transaction not found for reference: " + reference);
    }
}
