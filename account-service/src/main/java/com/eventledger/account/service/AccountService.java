package com.eventledger.account.service;

import com.eventledger.account.dto.AccountResponse;
import com.eventledger.account.dto.BalanceResponse;
import com.eventledger.account.dto.TransactionRequest;
import com.eventledger.account.dto.TransactionResponse;
import com.eventledger.account.model.Transaction;
import com.eventledger.account.repository.TransactionRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Slf4j
public class AccountService {
    
    private final TransactionRepository transactionRepository;
    private final Counter transactionAppliedCounter;
    private final Counter transactionDuplicateCounter;
    
    public AccountService(
            TransactionRepository transactionRepository,
            MeterRegistry meterRegistry) {
        this.transactionRepository = transactionRepository;
        
        // Custom metrics
        this.transactionAppliedCounter = Counter.builder("transactions.applied")
                .description("Total number of transactions applied")
                .register(meterRegistry);
        
        this.transactionDuplicateCounter = Counter.builder("transactions.duplicate")
                .description("Total number of duplicate transaction attempts")
                .register(meterRegistry);
    }
    
    @Transactional
    public void applyTransaction(String accountId, TransactionRequest request) {
        MDC.put("accountId", accountId);
        MDC.put("eventId", request.getEventId());
        
        log.info("Applying transaction: accountId={}, eventId={}, type={}, amount={}", 
                accountId, request.getEventId(), request.getType(), request.getAmount());
        
        // Check for idempotency - if transaction already exists, skip it
        if (transactionRepository.existsByEventId(request.getEventId())) {
            log.info("Duplicate transaction detected: eventId={}", request.getEventId());
            transactionDuplicateCounter.increment();
            return;
        }
        
        // Create and save the transaction
        Transaction transaction = Transaction.builder()
                .accountId(accountId)
                .eventId(request.getEventId())
                .type(request.getType())
                .amount(request.getAmount())
                .currency(request.getCurrency())
                .eventTimestamp(request.getEventTimestamp())
                .build();
        
        transactionRepository.save(transaction);
        transactionAppliedCounter.increment();
        
        log.info("Transaction applied successfully: eventId={}", request.getEventId());
    }
    
    public BalanceResponse getBalance(String accountId) {
        MDC.put("accountId", accountId);
        log.debug("Calculating balance for account: {}", accountId);
        
        BigDecimal balance = transactionRepository.calculateBalance(accountId);
        
        return BalanceResponse.builder()
                .accountId(accountId)
                .balance(balance)
                .currency("USD")
                .build();
    }
    
    public AccountResponse getAccountDetails(String accountId) {
        MDC.put("accountId", accountId);
        log.debug("Retrieving account details for: {}", accountId);
        
        BigDecimal balance = transactionRepository.calculateBalance(accountId);
        List<Transaction> transactions = transactionRepository
                .findByAccountIdOrderByEventTimestampDesc(accountId)
                .stream()
                .limit(10)
                .collect(Collectors.toList());
        
        List<TransactionResponse> transactionResponses = transactions.stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
        
        return AccountResponse.builder()
                .accountId(accountId)
                .balance(balance)
                .currency("USD")
                .recentTransactions(transactionResponses)
                .build();
    }
    
    private TransactionResponse mapToResponse(Transaction transaction) {
        return TransactionResponse.builder()
                .eventId(transaction.getEventId())
                .type(transaction.getType())
                .amount(transaction.getAmount())
                .currency(transaction.getCurrency())
                .eventTimestamp(transaction.getEventTimestamp())
                .createdAt(transaction.getCreatedAt())
                .build();
    }
}
