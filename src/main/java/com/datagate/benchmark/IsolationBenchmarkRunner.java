package com.datagate.benchmark;

import com.datagate.budget.BudgetService;
import com.datagate.config.DataGateProperties;
import com.datagate.domain.CallerContext;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.Role;
import com.datagate.domain.TaskCommand;
import com.datagate.domain.TaskState;
import com.datagate.service.TaskOrchestrator;
import com.datagate.service.TaskView;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;

@Component
@ConditionalOnProperty(name = "datagate.benchmark.enabled", havingValue = "true")
public class IsolationBenchmarkRunner implements ApplicationRunner {

    private static final int CONCURRENCY = 4;
    private static final int ROUNDS = 3;
    private static final int WARMUP = 4;
    private static final String BUDGET_KEY = "EAST:ANALYST";
    private static final long BENCH_BUDGET = 1_000_000;

    private final TaskOrchestrator orchestrator;
    private final BudgetService budgetService;
    private final ExecutorService aiExecutor;
    private final int pooledSize;

    public IsolationBenchmarkRunner(TaskOrchestrator orchestrator, BudgetService budgetService,
                                    @Qualifier("aiExecutor") ExecutorService aiExecutor,
                                    DataGateProperties properties) {
        this.orchestrator = orchestrator;
        this.budgetService = budgetService;
        this.aiExecutor = aiExecutor;
        this.pooledSize = properties.aiPoolSize();
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        ThreadPoolExecutor pool = (ThreadPoolExecutor) aiExecutor;
        resize(pool, 1);
        runBatch(WARMUP);
        List<Long> serial = runRounds();

        resize(pool, pooledSize);
        runBatch(WARMUP);
        List<Long> isolated = runRounds();

        String report = render(serial, isolated);
        Files.createDirectories(Path.of("reports"));
        Files.writeString(Path.of("reports", "isolation-report.md"), report);
        System.out.println(report);
        System.out.println("隔离对照报告已写入 reports/isolation-report.md");
        System.exit(0);
    }

    private List<Long> runRounds() throws Exception {
        List<Long> samples = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            samples.addAll(runBatch(CONCURRENCY));
        }
        return samples;
    }

    private List<Long> runBatch(int count) throws Exception {
        budgetService.resetAccount(BUDGET_KEY, BENCH_BUDGET);
        ExecutorService clients = Executors.newFixedThreadPool(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Long>> futures = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            futures.add(clients.submit(() -> {
                start.await();
                long began = System.nanoTime();
                TaskView view = orchestrator.submit(new TaskCommand(UUID.randomUUID().toString(),
                        new CallerContext("bench", Role.ANALYST, "EAST"), "BI_QUERY",
                        "查询成交额", FaultProfile.SLOW_MODEL));
                long elapsed = (System.nanoTime() - began) / 1_000_000;
                if (view.state() != TaskState.SUCCEEDED) {
                    throw new IllegalStateException("基准任务未成功: " + view.state() + " " + view.failureCategory());
                }
                return elapsed;
            }));
        }
        start.countDown();
        List<Long> samples = new ArrayList<>();
        for (Future<Long> future : futures) {
            samples.add(future.get());
        }
        clients.shutdownNow();
        return samples;
    }

    private void resize(ThreadPoolExecutor pool, int size) throws InterruptedException {
        if (size > pool.getMaximumPoolSize()) {
            pool.setMaximumPoolSize(size);
            pool.setCorePoolSize(size);
        } else {
            pool.setCorePoolSize(size);
            pool.setMaximumPoolSize(size);
        }
        long deadline = System.currentTimeMillis() + 2_000;
        while (pool.getPoolSize() > size && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
    }

    private String render(List<Long> serial, List<Long> isolated) {
        StringBuilder builder = new StringBuilder();
        builder.append("# 隔离对照报告\n\n");
        builder.append("基准用 `SLOW_MODEL` 注入慢模型，Mock 解析固定耗时 150ms。");
        builder.append("每轮并发 4，跑 3 轮，批量前预热 4 条。");
        builder.append("受理为同步语义，延迟包含解析等待、状态落库与审计写入。\n\n");
        builder.append("| 模式 | AI 线程池 | 样本 | p50 (ms) | p95 (ms) | max (ms) |\n");
        builder.append("| --- | --- | --- | --- | --- | --- |\n");
        builder.append(row("串行（无隔离）", 1, serial));
        builder.append(row("隔离线程池", pooledSize, isolated));
        builder.append("\n复现命令：`mvn spring-boot:run \"-Dspring-boot.run.profiles=benchmark\"`。");
        builder.append("数字为本机实测，随机器负载变化。\n");
        return builder.toString();
    }

    private String row(String mode, int poolSize, List<Long> samples) {
        return String.format(Locale.ROOT, "| %s | %d | %d | %d | %d | %d |%n",
                mode, poolSize, samples.size(), percentile(samples, 50), percentile(samples, 95), max(samples));
    }

    private long percentile(List<Long> samples, double percentile) {
        List<Long> sorted = samples.stream().sorted().toList();
        int rank = (int) Math.ceil(percentile / 100.0 * sorted.size());
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, rank - 1)));
    }

    private long max(List<Long> samples) {
        return samples.stream().mapToLong(Long::longValue).max().orElse(0);
    }
}
