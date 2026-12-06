package com.datagate.ai;

import com.datagate.domain.StructuredIntent;
import com.datagate.domain.TaskCommand;

public interface IntentParser {

    StructuredIntent parse(TaskCommand command);
}
