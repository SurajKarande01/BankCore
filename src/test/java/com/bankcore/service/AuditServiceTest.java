package com.bankcore.service;

import com.bankcore.dto.response.AuditLogResponse;
import com.bankcore.entity.AuditLog;
import com.bankcore.repository.AuditLogRepository;
import com.bankcore.service.impl.AuditServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

    @Mock
    private AuditLogRepository auditLogRepository;

    private AuditServiceImpl auditService;

    @BeforeEach
    void setUp() {
        auditService = new AuditServiceImpl(auditLogRepository, Clock.systemDefaultZone());
    }

    @Test
    @DisplayName("Should normalize blank actor/ip and persist audit entry")
    void shouldPersistNormalizedAuditLog() {
        auditService.log("ACCOUNT", 10L, "CREATE_ACCOUNT", "  ", "Opened account", "SUCCESS", null);

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository).save(captor.capture());

        AuditLog saved = captor.getValue();
        assertEquals("ACCOUNT", saved.getEntityName());
        assertEquals(10L, saved.getEntityId());
        assertEquals("SYSTEM", saved.getTriggeredBy());
        assertEquals("127.0.0.1", saved.getIpAddress());
        assertNotNull(saved.getCreatedAt());
    }

    @Test
    @DisplayName("Should strip control characters from actor to prevent log injection")
    void shouldSanitizeControlCharsInAuditLog() {
        auditService.log("ACCOUNT", 11L, "DEPOSIT\r\nFAKE", "user\n[AUDIT]", "details", "SUCCESS", "127.0.0.1");

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository).save(captor.capture());

        AuditLog saved = captor.getValue();
        assertFalse(saved.getAction().contains("\n"));
        assertFalse(saved.getTriggeredBy().contains("\n"));
    }

    @Test
    @DisplayName("Should return mapped audit logs by actor")
    void shouldFetchLogsByActor() {
        AuditLog logEntry = AuditLog.builder()
                .id(1L)
                .entityName("TRANSACTION")
                .entityId(99L)
                .action("DEPOSIT")
                .triggeredBy("teller_01")
                .status("SUCCESS")
                .ipAddress("127.0.0.1")
                .createdAt(LocalDateTime.now())
                .build();

        when(auditLogRepository.findByTriggeredByOrderByCreatedAtDesc(eq("teller_01"), any(Pageable.class)))
                .thenReturn(List.of(logEntry));

        List<AuditLogResponse> responses = auditService.getLogsByActor(" teller_01 ");

        assertEquals(1, responses.size());
        assertEquals("DEPOSIT", responses.get(0).getAction());
    }
}
