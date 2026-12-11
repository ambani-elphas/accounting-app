package com.example.accounting;

import com.example.accounting.security.SecurityConfig;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Roadmap #16: every change is recorded, and editing or removing an audit row directly in the
 * database is detected. Tests that tamper with the table put it back afterwards.
 */
@SpringBootTest
class AuditLogTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static RequestPostProcessor accountant() {
        return user("accountant").roles(SecurityConfig.VIEWER, SecurityConfig.ACCOUNTANT);
    }

    private String createTransaction(String description) throws Exception {
        String body = mockMvc.perform(post("/api/transactions").with(accountant()).with(DashboardCsrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"description":"%s","category":"Audit","amount":12.50,"type":"EXPENSE"}
                                """.formatted(description)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asText();
    }

    private JsonNode latestEntries(int count) throws Exception {
        String body = mockMvc.perform(get("/api/audit").param("size", String.valueOf(count)).with(accountant()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("items");
    }

    private JsonNode verify() throws Exception {
        String body = mockMvc.perform(get("/api/audit/verify").with(accountant()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    @Test
    void createUpdateAndDeleteAreRecordedAsALinkedChain() throws Exception {
        String id = createTransaction("Printer paper");
        mockMvc.perform(put("/api/transactions/{id}", id).with(accountant()).with(DashboardCsrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"description":"Printer paper (corrected)","category":"Audit","amount":15.00,"type":"EXPENSE"}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/transactions/{id}", id).with(accountant()).with(DashboardCsrf.token()))
                .andExpect(status().isNoContent());

        JsonNode entries = latestEntries(3); // newest first
        assertThat(entries).hasSize(3);
        assertThat(entries.get(0).get("action").asText()).isEqualTo("DELETE");
        assertThat(entries.get(1).get("action").asText()).isEqualTo("UPDATE");
        assertThat(entries.get(2).get("action").asText()).isEqualTo("CREATE");
        for (JsonNode entry : entries) {
            assertThat(entry.get("transactionId").asText()).isEqualTo(id);
            assertThat(entry.get("actor").asText()).isEqualTo("accountant");
        }
        assertThat(entries.get(2).get("details").get("description").asText()).isEqualTo("Printer paper");
        assertThat(entries.get(1).get("details").get("amount").asText()).isEqualTo("15.00");
        // The deleted transaction's last state is kept in the trail.
        assertThat(entries.get(0).get("details").get("description").asText()).isEqualTo("Printer paper (corrected)");

        // Each entry points at the one before it.
        assertThat(entries.get(0).get("previousHash").asText()).isEqualTo(entries.get(1).get("hash").asText());
        assertThat(entries.get(1).get("previousHash").asText()).isEqualTo(entries.get(2).get("hash").asText());
        assertThat(entries.get(0).get("seq").asLong()).isEqualTo(entries.get(2).get("seq").asLong() + 2);
    }

    @Test
    void untouchedChainVerifies() throws Exception {
        createTransaction("Coffee beans");

        JsonNode result = verify();
        assertThat(result.get("valid").asBoolean()).isTrue();
        assertThat(result.get("entriesChecked").asLong()).isEqualTo(result.get("headSeq").asLong()).isPositive();
        assertThat(result.get("headHash").asText()).isEqualTo(latestEntries(1).get(0).get("hash").asText());
    }

    @Test
    void editingAnEntryInTheDatabaseIsDetected() throws Exception {
        createTransaction("Office chair");
        long seq = latestEntries(1).get(0).get("seq").asLong();
        String original = jdbc.queryForObject("select details from audit_log where seq = ?", String.class, seq);

        // Someone with database access lowers the amount in the trail.
        jdbc.update("update audit_log set details = ? where seq = ?", original.replace("12.50", "1.25"), seq);
        try {
            JsonNode result = verify();
            assertThat(result.get("valid").asBoolean()).isFalse();
            assertThat(result.get("firstInvalidSeq").asLong()).isEqualTo(seq);
            assertThat(result.get("problem").asText()).contains("modified");
        } finally {
            jdbc.update("update audit_log set details = ? where seq = ?", original, seq);
        }
        assertThat(verify().get("valid").asBoolean()).isTrue();
    }

    @Test
    void deletingAnEntryFromTheMiddleIsDetected() throws Exception {
        createTransaction("Desk lamp");
        createTransaction("Monitor arm");
        long middle = latestEntries(2).get(1).get("seq").asLong();
        Map<String, Object> row = jdbc.queryForMap("select * from audit_log where seq = ?", middle);

        jdbc.update("delete from audit_log where seq = ?", middle);
        try {
            JsonNode result = verify();
            assertThat(result.get("valid").asBoolean()).isFalse();
            assertThat(result.get("firstInvalidSeq").asLong()).isEqualTo(middle);
            assertThat(result.get("problem").asText()).contains("missing");
        } finally {
            reinsert(row);
        }
        assertThat(verify().get("valid").asBoolean()).isTrue();
    }

    @Test
    void deletingTheNewestEntryIsDetected() throws Exception {
        createTransaction("Whiteboard");
        long newest = latestEntries(1).get(0).get("seq").asLong();
        Map<String, Object> row = jdbc.queryForMap("select * from audit_log where seq = ?", newest);

        jdbc.update("delete from audit_log where seq = ?", newest);
        try {
            JsonNode result = verify();
            assertThat(result.get("valid").asBoolean()).isFalse();
            assertThat(result.get("problem").asText()).contains("removed from the end");
        } finally {
            reinsert(row);
        }
        assertThat(verify().get("valid").asBoolean()).isTrue();
    }

    @Test
    void onlyAccountantsCanReadTheAuditTrail() throws Exception {
        mockMvc.perform(get("/api/audit")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/audit").with(user("viewer").roles(SecurityConfig.VIEWER)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/audit/verify").with(user("viewer").roles(SecurityConfig.VIEWER)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/audit").with(accountant()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
    }

    private void reinsert(Map<String, Object> row) {
        jdbc.update("insert into audit_log (seq, occurred_at, actor, action, transaction_id, details, previous_hash, hash) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?)",
                value(row, "seq"), value(row, "occurred_at"), value(row, "actor"), value(row, "action"),
                value(row, "transaction_id"), value(row, "details"), value(row, "previous_hash"), value(row, "hash"));
    }

    /** H2 returns column names in upper case. */
    private static Object value(Map<String, Object> row, String column) {
        return row.containsKey(column) ? row.get(column) : row.get(column.toUpperCase());
    }
}
