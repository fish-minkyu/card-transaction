package com.example.transaction.batch;

import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
public class BatchController {
    private final JobOperator jobOperator;
    private final Job settlementJob;
    private final Job pointExpireJob;

    @PostMapping("/batch/settlement")
    public String runSettlement(
        @RequestParam
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate date
    ) throws Exception {
        // 1. 실행 파라미터: 몇 월 며칠 정산인지
        JobParameters params = new JobParametersBuilder()
            .addLocalDate("settleDate", date)
            .toJobParameters();

        // 2. Job 실행
        JobExecution execution = jobOperator.start(settlementJob, params);

        // 3. 실행 결과 상태(COMPLETEED, FAILED 등) 반환
        return execution.getStatus().toString();
    }

    @PostMapping("/batch/point-expire")
    public String runPointExpire(
        @RequestParam
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate date
    ) throws Exception {
        JobParameters params = new JobParametersBuilder()
            .addLocalDate("baseDate", date)
            .toJobParameters();

        JobExecution execution = jobOperator.start(pointExpireJob, params);
        return execution.getStatus().toString();
    }
}
