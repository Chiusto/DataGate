package com.datagate.domain;

import java.util.Set;

public record RedactionPolicy(String fieldName, MaskType maskType, Set<Role> visibleRoles) {
}
