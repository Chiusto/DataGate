package com.datagate.store;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public class EntityDirectoryRepository {

    private final JdbcTemplate jdbc;

    public EntityDirectoryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<String> findDeptIdsByEntityName(String entityName) {
        return jdbc.queryForList(
                "SELECT dept_id FROM entity_directory WHERE entity_name = ? ORDER BY dept_id",
                String.class, entityName);
    }

    public Map<String, List<String>> findAll() {
        Map<String, List<String>> entities = new LinkedHashMap<>();
        jdbc.query("SELECT entity_name, dept_id FROM entity_directory ORDER BY entity_name, dept_id",
                (RowCallbackHandler) resultSet -> entities
                        .computeIfAbsent(resultSet.getString("entity_name"), key -> new ArrayList<>())
                        .add(resultSet.getString("dept_id")));
        return entities;
    }
}
