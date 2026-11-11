package com.bankcore.controller;

import com.bankcore.exception.GlobalExceptionHandler;
import com.bankcore.exception.TransactionNotFoundException;
import com.bankcore.service.AccountService;
import com.bankcore.service.StatementService;
import com.bankcore.service.TransactionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AccountController.class, TransactionController.class, StatementController.class})
@Import(GlobalExceptionHandler.class)
class ControllerValidationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AccountService accountService;

    @MockBean
    private TransactionService transactionService;

    @MockBean
    private StatementService statementService;

    @Test
    @DisplayName("Should reject account creation with >2 decimal places or invalid phone format with 400")
    void shouldRejectInvalidCreateAccountPayload() throws Exception {
        String badPayload = """
                {
                  "accountHolderName": "Suraj Karande",
                  "email": "suraj@bankcore.com",
                  "phoneNumber": "98765+43210",
                  "accountType": "SAVINGS",
                  "initialDeposit": 100.123
                }
                """;

        mockMvc.perform(post("/api/v1/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.phoneNumber").exists())
                .andExpect(jsonPath("$.validationErrors.initialDeposit").exists());
    }

    @Test
    @DisplayName("Should return 400 when unsupported sortBy property is requested")
    void shouldRejectUnsupportedSortByField() throws Exception {
        mockMvc.perform(get("/api/v1/accounts").param("sortBy", "nonExistentField"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid Transaction"));
    }

    @Test
    @DisplayName("Should return 400 when required statement query parameters are missing")
    void shouldReturn400WhenStatementParamsMissing() throws Exception {
        mockMvc.perform(get("/api/v1/statements/AC1000000001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Missing Parameter"));
    }

    @Test
    @DisplayName("Should return 404 when transaction reference is not found")
    void shouldReturn404ForMissingTransactionReference() throws Exception {
        when(transactionService.getTransactionByReference("TXN-404"))
                .thenThrow(TransactionNotFoundException.forReference("TXN-404"));

        mockMvc.perform(get("/api/v1/transactions/TXN-404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("Should include security and no-cache headers on API responses")
    void shouldIncludeSecurityHeadersOnApiResponses() throws Exception {
        mockMvc.perform(get("/api/v1/accounts").param("sortBy", "nonExistentField"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0"));
    }

    @Test
    @DisplayName("Should return generic 500 message without leaking internal exception details")
    void shouldMaskInternalErrorsOn500() throws Exception {
        when(accountService.getAccountByNumber("AC1000000001"))
                .thenThrow(new RuntimeException("jdbc:mysql://secret-internal-host:3306 failed"));

        mockMvc.perform(get("/api/v1/accounts/AC1000000001"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected server error occurred"));
    }
}
