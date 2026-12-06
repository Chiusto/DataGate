package com.datagate.exec;

import java.util.List;
import java.util.Map;

public record ExecutionResult(List<Map<String, Object>> rows, long scannedRows, long affectedRows,
                              boolean redactionApplied) {
}
