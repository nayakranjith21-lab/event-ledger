package com.eventledger.account;

import com.eventledger.account.dto.AccountResponse;
import com.eventledger.account.dto.BalanceResponse;
import com.eventledger.account.dto.TransactionRequest;
import com.eventledger.account.model.TransactionType;
import com.eventledger.account.repository.TransactionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Instant;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AccountServiceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TransactionRepository transactionRepository;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
    }

    @Test
    void testApplyTransaction_Success() throws Exception {
        TransactionRequest request = createTransactionRequest("evt-001", TransactionType.CREDIT, "100.00");

        mockMvc.perform(post("/accounts/acct-123/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        assertEquals(1, transactionRepository.count());
    }

    @Test
    void testApplyTransaction_Idempotency() throws Exception {
        TransactionRequest request = createTransactionRequest("evt-002", TransactionType.CREDIT, "100.00");

        // First submission
        mockMvc.perform(post("/accounts/acct-123/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        // Second submission - should be idempotent
        mockMvc.perform(post("/accounts/acct-123/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        // Verify only one transaction was created
        assertEquals(1, transactionRepository.count());
    }

    @Test
    void testGetBalance_CalculatesCorrectly() throws Exception {
        // Apply multiple transactions
        applyTransaction("acct-999", "evt-101", TransactionType.CREDIT, "100.00");
        applyTransaction("acct-999", "evt-102", TransactionType.CREDIT, "50.00");
        applyTransaction("acct-999", "evt-103", TransactionType.DEBIT, "30.00");

        // Get balance
        MvcResult result = mockMvc.perform(get("/accounts/acct-999/balance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value("acct-999"))
                .andExpect(jsonPath("$.balance").value(120.00))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andReturn();
    }

    @Test
    void testGetBalance_EmptyAccount() throws Exception {
        mockMvc.perform(get("/accounts/acct-empty/balance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value("acct-empty"))
                .andExpect(jsonPath("$.balance").value(0));
    }

    @Test
    void testGetAccountDetails_WithTransactions() throws Exception {
        // Apply transactions
        applyTransaction("acct-888", "evt-201", TransactionType.CREDIT, "100.00");
        applyTransaction("acct-888", "evt-202", TransactionType.DEBIT, "25.00");

        mockMvc.perform(get("/accounts/acct-888"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value("acct-888"))
                .andExpect(jsonPath("$.balance").value(75.00))
                .andExpect(jsonPath("$.recentTransactions", hasSize(2)));
    }

    @Test
    void testHealthEndpoint() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("account-service"));
    }

    @Test
    void testTraceIdPropagation() throws Exception {
        TransactionRequest request = createTransactionRequest("evt-trace-001", TransactionType.CREDIT, "100.00");

        MvcResult result = mockMvc.perform(post("/accounts/acct-123/transactions")
                        .header("X-Trace-Id", "test-trace-456")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-Trace-Id"))
                .andReturn();

        String traceId = result.getResponse().getHeader("X-Trace-Id");
        assertEquals("test-trace-456", traceId);
    }

    @Test
    void testValidation_MissingFields() throws Exception {
        TransactionRequest request = TransactionRequest.builder()
                .eventId("")
                .type(TransactionType.CREDIT)
                .amount(new BigDecimal("100.00"))
                .currency("USD")
                .eventTimestamp(Instant.now())
                .build();

        mockMvc.perform(post("/accounts/acct-123/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    private void applyTransaction(String accountId, String eventId, TransactionType type, String amount) throws Exception {
        TransactionRequest request = createTransactionRequest(eventId, type, amount);
        
        mockMvc.perform(post("/accounts/" + accountId + "/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)));
    }

    private TransactionRequest createTransactionRequest(String eventId, TransactionType type, String amount) {
        return TransactionRequest.builder()
                .eventId(eventId)
                .type(type)
                .amount(new BigDecimal(amount))
                .currency("USD")
                .eventTimestamp(Instant.now())
                .build();
    }
}
