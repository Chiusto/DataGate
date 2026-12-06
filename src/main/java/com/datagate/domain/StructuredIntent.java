package com.datagate.domain;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "kind")
@JsonSubTypes({
        @JsonSubTypes.Type(value = QueryIntent.class, name = "QUERY"),
        @JsonSubTypes.Type(value = ActionIntent.class, name = "ACTION")
})
public sealed interface StructuredIntent permits QueryIntent, ActionIntent {
}
