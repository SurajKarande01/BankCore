package com.bankcore.service.impl;

import com.bankcore.dto.response.AuditLogResponse;
import com.bankcore.entity.AuditLog;
import com.bankcore.repository.AuditLogRepository;
import com.bankcore.service.AuditService;
import com.bankcore.util.PrivacyUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuditServiceImpl implements AuditService {

    private static final int MAX_AUDIT_RESULTS = 100;

    private final AuditLogRepository auditLogRepository;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void log(String entityName, Long entityId, String action, String triggeredBy, String details, String status, String ipAddress) {
        String safeEntity = entityName != null ? PrivacyUtils.sanitizeForLog(entityName) : "UNKNOWN";
        String safeAction = action != null ? PrivacyUtils.sanitizeForLog(action) : "UNKNOWN";
        String actor = (triggeredBy != null && !triggeredBy.trim().isEmpty())
                ? PrivacyUtils.sanitizeForLog(triggeredBy.trim())
                : "SYSTEM";
        String logStatus = status != null ? PrivacyUtils.sanitizeForLog(status) : "SUCCESS";
        String ip = (ipAddress != null && !ipAddress.trim().isEmpty())
                ? PrivacyUtils.sanitizeForLog(ipAddress.trim())
                : "127.0.0.1";

        AuditLog auditLog = AuditLog.builder()
                .entityName(safeEntity)
                .entityId(entityId)
                .action(safeAction)
                .triggeredBy(actor)
                .details(details)
                .status(logStatus)
                .ipAddress(ip)
                .createdAt(now())
                .build();

        auditLogRepository.save(auditLog);
        log.info("[AUDIT] Action: {} on Entity: {} (ID: {}) by Actor: '{}' - Status: {}",
                safeAction, safeEntity, entityId, actor, logStatus);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditLogResponse> getLogsForEntity(String entityName, Long entityId) {
        return auditLogRepository.findByEntityNameAndEntityIdOrderByCreatedAtDesc(
                        entityName, entityId, PageRequest.of(0, MAX_AUDIT_RESULTS))
                .stream()
                .map(AuditLogResponse::fromEntity)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditLogResponse> getLogsByActor(String actor) {
        String cleanActor = actor != null ? actor.trim() : "";
        return auditLogRepository.findByTriggeredByOrderByCreatedAtDesc(
                        cleanActor, PageRequest.of(0, MAX_AUDIT_RESULTS))
                .stream()
                .map(AuditLogResponse::fromEntity)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditLogResponse> getAllLogs() {
        return auditLogRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, MAX_AUDIT_RESULTS))
                .stream()
                .map(AuditLogResponse::fromEntity)
                .toList();
    }

    private LocalDateTime now() {
        return clock != null ? LocalDateTime.now(clock) : LocalDateTime.now();
    }
}
