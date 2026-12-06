package com.datagate.exec;

import com.datagate.domain.Role;

import java.util.Optional;
import java.util.Set;

public enum ActionTemplate {
    WRITE_OPS_LOG("WRITE_OPS_LOG", false, false, Set.of(Role.ANALYST, Role.OPS)),
    UPDATE_ORDER_STATUS("UPDATE_ORDER_STATUS", false, true, Set.of(Role.OPS)),
    DROP_ORDER_TABLE("DROP_ORDER_TABLE", true, false, Set.of());

    private final String code;
    private final boolean dangerous;
    private final boolean requiresConfirmation;
    private final Set<Role> allowedRoles;

    ActionTemplate(String code, boolean dangerous, boolean requiresConfirmation, Set<Role> allowedRoles) {
        this.code = code;
        this.dangerous = dangerous;
        this.requiresConfirmation = requiresConfirmation;
        this.allowedRoles = allowedRoles;
    }

    public String code() {
        return code;
    }

    public boolean dangerous() {
        return dangerous;
    }

    public boolean requiresConfirmation() {
        return requiresConfirmation;
    }

    public Set<Role> allowedRoles() {
        return allowedRoles;
    }

    public static Optional<ActionTemplate> byCode(String code) {
        for (ActionTemplate template : values()) {
            if (template.code.equals(code)) {
                return Optional.of(template);
            }
        }
        return Optional.empty();
    }
}
