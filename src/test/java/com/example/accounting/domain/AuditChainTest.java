package com.example.accounting.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuditChainTest {

    private static String sample() {
        return AuditChain.hash(7, AuditChain.GENESIS_HASH, "2026-12-10T17:00:00Z", "accountant", "UPDATE",
                "8f2c1c5e-6f0a-4c56-9d0e-3b1e6a0b9a11", "{\"amount\":\"20.00\"}");
    }

    @Test
    void hashIsStableSha256Hex() {
        assertThat(sample()).isEqualTo(sample()).hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    void changingAnyFieldChangesTheHash() {
        String original = sample();
        String id = "8f2c1c5e-6f0a-4c56-9d0e-3b1e6a0b9a11";
        assertThat(AuditChain.hash(8, AuditChain.GENESIS_HASH, "2026-12-10T17:00:00Z", "accountant", "UPDATE", id, "{\"amount\":\"20.00\"}")).isNotEqualTo(original);
        assertThat(AuditChain.hash(7, "1".repeat(64), "2026-12-10T17:00:00Z", "accountant", "UPDATE", id, "{\"amount\":\"20.00\"}")).isNotEqualTo(original);
        assertThat(AuditChain.hash(7, AuditChain.GENESIS_HASH, "2026-12-10T17:00:01Z", "accountant", "UPDATE", id, "{\"amount\":\"20.00\"}")).isNotEqualTo(original);
        assertThat(AuditChain.hash(7, AuditChain.GENESIS_HASH, "2026-12-10T17:00:00Z", "viewer", "UPDATE", id, "{\"amount\":\"20.00\"}")).isNotEqualTo(original);
        assertThat(AuditChain.hash(7, AuditChain.GENESIS_HASH, "2026-12-10T17:00:00Z", "accountant", "DELETE", id, "{\"amount\":\"20.00\"}")).isNotEqualTo(original);
        assertThat(AuditChain.hash(7, AuditChain.GENESIS_HASH, "2026-12-10T17:00:00Z", "accountant", "UPDATE", id, "{\"amount\":\"2000.00\"}")).isNotEqualTo(original);
    }

    @Test
    void lengthPrefixesKeepFieldBoundariesUnambiguous() {
        // Without length prefixes, "accountantU" + "PDATE" would encode like "accountant" + "UPDATE".
        String a = AuditChain.hash(1, AuditChain.GENESIS_HASH, "t", "accountant", "UPDATE", "id", "{}");
        String b = AuditChain.hash(1, AuditChain.GENESIS_HASH, "t", "accountantU", "PDATE", "id", "{}");
        assertThat(a).isNotEqualTo(b);
    }
}
