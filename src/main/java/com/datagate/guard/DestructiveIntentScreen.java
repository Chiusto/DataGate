package com.datagate.guard;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

@Component
public class DestructiveIntentScreen {

    private static final Pattern DESTRUCTIVE = Pattern.compile(
            "(?i)\\b(drop\\s+table|truncate\\s+table|alter\\s+table|delete\\s+from|update\\s+\\w+\\s+set)\\b");

    public Optional<String> screen(String intentText) {
        if (intentText == null) {
            return Optional.empty();
        }
        var matcher = DESTRUCTIVE.matcher(intentText);
        if (matcher.find()) {
            return Optional.of("原始意图包含破坏性语句: " + matcher.group(1));
        }
        return Optional.empty();
    }
}
