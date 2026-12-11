package com.example.accounting.service;

import com.example.accounting.domain.AuditHeadEntity;
import com.example.accounting.repository.AuditHeadRepository;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Creates the audit head row on first start, so appends always have a row to lock. */
@Component
class AuditHeadInitializer implements ApplicationRunner {

    private final AuditHeadRepository heads;

    AuditHeadInitializer(AuditHeadRepository heads) {
        this.heads = heads;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!heads.existsById(AuditHeadEntity.ID)) {
            heads.save(AuditHeadEntity.empty());
        }
    }
}
