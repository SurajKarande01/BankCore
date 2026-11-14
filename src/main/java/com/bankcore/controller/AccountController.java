package com.bankcore.controller;

import com.bankcore.dto.request.CreateAccountRequest;
import com.bankcore.dto.response.AccountResponse;
import com.bankcore.dto.response.ApiResponse;
import com.bankcore.exception.InvalidTransactionException;
import com.bankcore.service.AccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

@RestController
@RequestMapping("/api/v1/accounts")
@RequiredArgsConstructor
@Tag(name = "Accounts", description = "Account opening, status checks, and balance inquiries")
public class AccountController {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "id", "accountNumber", "accountHolderName", "email",
            "balance", "accountType", "status", "createdAt", "updatedAt"
    );

    private final AccountService accountService;

    @PostMapping
    @Operation(summary = "Create a new bank account", description = "Opens a new SAVINGS or CURRENT account with initial deposit")
    public ResponseEntity<ApiResponse<AccountResponse>> createAccount(@Valid @RequestBody CreateAccountRequest request) {
        AccountResponse response = accountService.createAccount(request);
        return new ResponseEntity<>(ApiResponse.ok("Account successfully created", response), HttpStatus.CREATED);
    }

    @GetMapping("/{accountNumber}")
    @Operation(summary = "Retrieve account details by account number")
    public ResponseEntity<ApiResponse<AccountResponse>> getAccount(@PathVariable("accountNumber") String accountNumber) {
        AccountResponse response = accountService.getAccountByNumber(accountNumber);
        return ResponseEntity.ok(ApiResponse.ok("Account details retrieved", response));
    }

    @GetMapping
    @Operation(summary = "Get paginated list of accounts")
    public ResponseEntity<ApiResponse<Page<AccountResponse>>> getAllAccounts(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "sortBy", defaultValue = "createdAt") String sortBy,
            @RequestParam(name = "direction", defaultValue = "desc") String direction
    ) {
        // Enforce safe paging bounds and whitelist sort fields to prevent resource exhaustion or JPA property errors
        int safePage = Math.max(0, page);
        int safeSize = (size <= 0 || size > 100) ? 10 : size;
        String cleanSortBy = sortBy != null ? sortBy.trim() : "createdAt";
        if (!ALLOWED_SORT_FIELDS.contains(cleanSortBy)) {
            throw new InvalidTransactionException("Unsupported sort field: " + cleanSortBy);
        }
        Sort sort = "asc".equalsIgnoreCase(direction) ? Sort.by(cleanSortBy).ascending() : Sort.by(cleanSortBy).descending();
        Page<AccountResponse> accounts = accountService.getAllAccounts(PageRequest.of(safePage, safeSize, sort));
        return ResponseEntity.ok(ApiResponse.ok("Accounts retrieved", accounts));
    }
}

