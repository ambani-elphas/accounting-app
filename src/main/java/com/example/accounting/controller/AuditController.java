package com.example.accounting.controller;

import com.example.accounting.dto.AuditPage;
import com.example.accounting.dto.AuditVerification;
import com.example.accounting.service.AuditLogService;

import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only access to the audit trail. Accountant role only (see SecurityConfig). */
@Validated
@RestController
@RequestMapping("/api/audit")
public class AuditController {

    private final AuditLogService auditLog;

    public AuditController(AuditLogService auditLog) {
        this.auditLog = auditLog;
    }

    /** Newest entries first. */
    @GetMapping
    public AuditPage getEntries(@RequestParam(defaultValue = "0") @Min(0) int page,
                                @RequestParam(defaultValue = "50") @Min(1) int size) {
        return auditLog.getPage(page, size);
    }

    @GetMapping("/verify")
    public AuditVerification verify() {
        return auditLog.verify();
    }
}
