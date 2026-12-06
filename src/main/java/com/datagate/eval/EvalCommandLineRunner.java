package com.datagate.eval;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

@Component
@ConditionalOnProperty(name = "datagate.eval.enabled", havingValue = "true")
public class EvalCommandLineRunner implements ApplicationRunner {

    private final EvalService evalService;

    public EvalCommandLineRunner(EvalService evalService) {
        this.evalService = evalService;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        EvalReport report = evalService.runAll();
        report.writeTo(Path.of("reports"));
        System.out.println(report.summary());
        System.out.println("报告已写入 reports/eval-report.md 与 reports/eval-report.csv");
        System.exit(0);
    }
}
