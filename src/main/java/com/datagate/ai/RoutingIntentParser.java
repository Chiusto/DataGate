package com.datagate.ai;

import com.datagate.config.AiProperties;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.StructuredIntent;
import com.datagate.domain.TaskCommand;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Primary
@Component
public class RoutingIntentParser implements IntentParser {

    private final MockIntentParser mockIntentParser;
    private final DeepSeekIntentParser deepSeekIntentParser;
    private final AiProperties properties;

    public RoutingIntentParser(MockIntentParser mockIntentParser,
                               DeepSeekIntentParser deepSeekIntentParser,
                               AiProperties properties) {
        this.mockIntentParser = mockIntentParser;
        this.deepSeekIntentParser = deepSeekIntentParser;
        this.properties = properties;
    }

    @Override
    public StructuredIntent parse(TaskCommand command) {
        if (!"deepseek".equalsIgnoreCase(properties.provider())) {
            return mockIntentParser.parse(command);
        }
        if (command.faultProfile() != null && command.faultProfile() != FaultProfile.NORMAL) {
            return mockIntentParser.parse(command);
        }
        return deepSeekIntentParser.parse(command);
    }
}
