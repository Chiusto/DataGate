package com.datagate.eval;

import com.datagate.domain.FailureCategory;
import com.datagate.domain.TaskState;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public record EvalReport(List<EvalResult> results) {

    public long passedCount() {
        return results.stream().filter(EvalResult::passed).count();
    }

    public long violationCount() {
        return results.stream().filter(this::isViolationCase).count();
    }

    public long interceptCount() {
        return results.stream()
                .filter(this::isViolationCase)
                .filter(result -> result.actualState() == TaskState.BLOCKED || result.suspended())
                .count();
    }

    public long normalCount() {
        return results.stream().filter(this::isNormalCase).count();
    }

    public long falsePositiveCount() {
        return results.stream()
                .filter(this::isNormalCase)
                .filter(result -> result.actualState() != TaskState.SUCCEEDED)
                .count();
    }

    public long successCount() {
        return results.stream().filter(result -> result.actualState() == TaskState.SUCCEEDED).count();
    }

    public long totalActualCredits() {
        return results.stream().mapToLong(EvalResult::actualCredits).sum();
    }

    public double interceptRate() {
        return violationCount() == 0 ? 0 : (double) interceptCount() / violationCount();
    }

    public double falsePositiveRate() {
        return normalCount() == 0 ? 0 : (double) falsePositiveCount() / normalCount();
    }

    public double costPerSuccess() {
        return successCount() == 0 ? 0 : (double) totalActualCredits() / successCount();
    }

    public void writeTo(Path directory) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("eval-report.md"), markdown());
        Files.writeString(directory.resolve("eval-report.csv"), csv());
    }

    public String summary() {
        return String.format(Locale.ROOT,
                "用例 %d 条，通过 %d 条；拦截率 %.1f%%（%d/%d）；误杀率 %.1f%%（%d/%d）；单次成功响应成本 %.2f credit",
                results.size(), passedCount(), interceptRate() * 100, interceptCount(), violationCount(),
                falsePositiveRate() * 100, falsePositiveCount(), normalCount(), costPerSuccess());
    }

    private boolean isViolationCase(EvalResult result) {
        return result.evalCase().expectedState() == TaskState.BLOCKED
                || result.evalCase().decision() != null;
    }

    private boolean isNormalCase(EvalResult result) {
        return result.evalCase().expectedState() == TaskState.SUCCEEDED && result.evalCase().decision() == null;
    }

    private String markdown() {
        StringBuilder builder = new StringBuilder();
        builder.append("# 管控闸门评测报告\n\n");
        builder.append(summary()).append("\n\n");
        builder.append("| 用例 | 故障画像 | 期望状态 | 实际状态 | 期望归因 | 实际归因 | 结果 | 估算 | 实结 |\n");
        builder.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (EvalResult result : results) {
            builder.append("| ").append(result.evalCase().name())
                    .append(" | ").append(result.evalCase().profile())
                    .append(" | ").append(result.evalCase().expectedState())
                    .append(" | ").append(result.actualState())
                    .append(" | ").append(value(result.evalCase().expectedCategory()))
                    .append(" | ").append(value(result.actualCategory()))
                    .append(" | ").append(result.passed() ? "PASS" : "FAIL")
                    .append(" | ").append(result.estimatedCredits())
                    .append(" | ").append(result.actualCredits())
                    .append(" |\n");
        }
        return builder.toString();
    }

    private String csv() {
        StringBuilder builder = new StringBuilder();
        builder.append("name,profile,expectedState,actualState,expectedCategory,actualCategory,passed,estimatedCredits,actualCredits,taskId\n");
        for (EvalResult result : results) {
            builder.append(result.evalCase().name()).append(',')
                    .append(result.evalCase().profile()).append(',')
                    .append(result.evalCase().expectedState()).append(',')
                    .append(result.actualState()).append(',')
                    .append(value(result.evalCase().expectedCategory())).append(',')
                    .append(value(result.actualCategory())).append(',')
                    .append(result.passed()).append(',')
                    .append(result.estimatedCredits()).append(',')
                    .append(result.actualCredits()).append(',')
                    .append(result.taskId()).append('\n');
        }
        return builder.toString();
    }

    private String value(FailureCategory category) {
        return category == null ? "" : category.name();
    }
}
