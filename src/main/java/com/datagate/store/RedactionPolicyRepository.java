package com.datagate.store;

import com.datagate.domain.MaskType;
import com.datagate.domain.RedactionPolicy;
import com.datagate.domain.Role;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Repository
@DependsOnDatabaseInitialization
public class RedactionPolicyRepository {

    private final JdbcTemplate jdbc;
    private final Map<String, RedactionPolicy> policies;

    public RedactionPolicyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        List<RedactionPolicy> rows = jdbc.query("SELECT * FROM redaction_policy",
                (rs, rowNum) -> new RedactionPolicy(rs.getString("field_name"),
                        MaskType.valueOf(rs.getString("mask_type")),
                        roles(rs.getString("visible_roles"))));
        this.policies = rows.stream().collect(Collectors.toMap(
                policy -> policy.fieldName().toLowerCase(Locale.ROOT),
                Function.identity()));
    }

    public Optional<RedactionPolicy> findByField(String fieldName) {
        return Optional.ofNullable(policies.get(fieldName.toLowerCase(Locale.ROOT)));
    }

    private Set<Role> roles(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .map(Role::valueOf)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
