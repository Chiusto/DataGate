package com.datagate.domain;

import java.util.Map;

public record ActionIntent(String templateCode, Map<String, String> params) implements StructuredIntent {

    public ActionIntent {
        params = params == null ? Map.of() : Map.copyOf(params);
    }

    public String param(String key) {
        return params.get(key);
    }
}
