package com.datagate.guard;

import com.datagate.domain.CallerContext;
import com.datagate.domain.MaskType;
import com.datagate.domain.RedactionPolicy;
import com.datagate.store.RedactionPolicyRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class Redactor {

    private final RedactionPolicyRepository policyRepository;

    public Redactor(RedactionPolicyRepository policyRepository) {
        this.policyRepository = policyRepository;
    }

    public RedactionResult redact(List<Map<String, Object>> rows, CallerContext caller) {
        List<Map<String, Object>> redacted = new ArrayList<>(rows.size());
        boolean applied = false;
        for (Map<String, Object> row : rows) {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : row.entrySet()) {
                RedactionPolicy policy = policyRepository.findByField(entry.getKey()).orElse(null);
                boolean mask = policy != null
                        && policy.maskType() != MaskType.NONE
                        && !policy.visibleRoles().contains(caller.role());
                if (mask) {
                    copy.put(entry.getKey(), mask(entry.getValue(), policy.maskType()));
                    applied = true;
                } else {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
            redacted.add(copy);
        }
        return new RedactionResult(redacted, applied);
    }

    private Object mask(Object value, MaskType type) {
        if (value == null) {
            return null;
        }
        if (type == MaskType.FULL) {
            return "***";
        }
        String text = String.valueOf(value);
        if (text.length() <= 4) {
            return "***";
        }
        return text.substring(0, 3) + "*".repeat(text.length() - 5) + text.substring(text.length() - 2);
    }
}
