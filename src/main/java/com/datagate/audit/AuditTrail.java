package com.datagate.audit;

import com.datagate.domain.AuditEvent;
import com.datagate.domain.AuditEventType;
import com.datagate.service.JsonSupport;
import com.datagate.store.AuditRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class AuditTrail {

    private final AuditRepository repository;
    private final JsonSupport jsonSupport;

    public AuditTrail(AuditRepository repository, JsonSupport jsonSupport) {
        this.repository = repository;
        this.jsonSupport = jsonSupport;
    }

    public void append(String taskId, AuditEventType type, Map<String, Object> payload, Instant now) {
        String json = payload == null || payload.isEmpty() ? null : jsonSupport.write(payload);
        repository.append(taskId, type, json, now);
    }

    public List<AuditEvent> findByTaskId(String taskId) {
        return repository.findByTaskId(taskId);
    }

    public static Map<String, Object> payload(Object... keyValues) {
        Map<String, Object> payload = new LinkedHashMap<>();
        for (int index = 0; index + 1 < keyValues.length; index += 2) {
            Object value = keyValues[index + 1];
            if (value != null) {
                payload.put(String.valueOf(keyValues[index]), value);
            }
        }
        return payload;
    }
}
