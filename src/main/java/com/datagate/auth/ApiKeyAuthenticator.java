package com.datagate.auth;

import com.datagate.config.DataGateProperties;
import com.datagate.config.DataGateProperties.ApiKeyIdentity;
import com.datagate.domain.CallerContext;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class ApiKeyAuthenticator {

    private final Map<String, ApiKeyIdentity> identities;

    public ApiKeyAuthenticator(DataGateProperties properties) {
        Map<String, ApiKeyIdentity> configured = properties.auth() == null || properties.auth().apiKeys() == null
                ? Map.of()
                : properties.auth().apiKeys();
        configured.forEach((key, identity) -> {
            if (key == null || key.isBlank() || identity.userId() == null || identity.role() == null
                    || identity.deptId() == null) {
                throw new IllegalStateException("datagate.auth.api-keys 配置不完整: " + key);
            }
        });
        this.identities = Map.copyOf(configured);
    }

    public CallerContext authenticate(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new UnauthorizedException("缺少 X-API-Key");
        }
        ApiKeyIdentity identity = identities.get(apiKey.trim());
        if (identity == null) {
            throw new UnauthorizedException("X-API-Key 无效");
        }
        return new CallerContext(identity.userId(), identity.role(), identity.deptId());
    }
}
