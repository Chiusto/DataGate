package com.datagate.guard;

import java.util.List;
import java.util.Map;

public record RedactionResult(List<Map<String, Object>> rows, boolean applied) {
}
