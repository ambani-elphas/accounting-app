package com.example.accounting.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * How an audit entry's hash is computed.
 *
 * <p>hash = SHA-256 over the entry's fields, each written as {@code <length>:<value>;}, starting
 * with a version tag. Length prefixes make the encoding unambiguous: moving characters from one
 * field to the next always changes the hash. Each entry includes the previous entry's hash, so
 * changing, removing or reordering any entry breaks every link after it.
 */
public final class AuditChain {

    /** The "previous hash" of the first entry. */
    public static final String GENESIS_HASH = "0".repeat(64);

    private static final String VERSION = "zen-audit-v1";

    private AuditChain() {
    }

    public static String hash(long seq, String previousHash, String occurredAt, String actor, String action,
                       String transactionId, String details) {
        StringBuilder canonical = new StringBuilder();
        for (String field : new String[]{VERSION, Long.toString(seq), previousHash, occurredAt, actor, action,
                transactionId, details}) {
            canonical.append(field.length()).append(':').append(field).append(';');
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", e);
        }
    }
}
