package com.datagate.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "datagate.ai")
public record AiProperties(
        @DefaultValue("mock") String provider,
        @DefaultValue("https://api.deepseek.com") String baseUrl,
        @DefaultValue("") String apiKey,
        @DefaultValue("deepseek-chat") String model,
        @DefaultValue("8000") long timeoutMs,
        @DefaultValue("0.0") double temperature
) {
}
