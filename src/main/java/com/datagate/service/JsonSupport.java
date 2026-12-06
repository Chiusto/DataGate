package com.datagate.service;

import com.datagate.domain.StructuredIntent;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class JsonSupport {

    private final ObjectMapper objectMapper;

    public JsonSupport(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("JSON 序列化失败", exception);
        }
    }

    public StructuredIntent readIntent(String json) {
        try {
            return objectMapper.readValue(json, StructuredIntent.class);
        } catch (Exception exception) {
            throw new IllegalStateException("结构化意图反序列化失败", exception);
        }
    }

    public List<Map<String, Object>> readRows(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception exception) {
            throw new IllegalStateException("结果反序列化失败", exception);
        }
    }
}
