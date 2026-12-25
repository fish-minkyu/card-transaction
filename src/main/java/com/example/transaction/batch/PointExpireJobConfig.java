package com.example.transaction.batch;

import com.example.transaction.entity.PointEarn;
import com.example.transaction.service.PointService;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.batch.MyBatisCursorItemReader;
import org.mybatis.spring.batch.builder.MyBatisCursorItemReaderBuilder;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDate;
import java.util.Map;

@Configuration
@RequiredArgsConstructor
public class PointExpireJobConfig {
    private final JobRepository jobRepository;
    private final PlatformTransactionManager transactionManager;
    private final SqlSessionFactory sqlSessionFactory;
    private final PointService pointService;

    @Bean
    public Job pointExpireJob() {
        return new JobBuilder("pointExpireJob", jobRepository)
            .start(pointExpireStep())
            .build();
    }

    @Bean
    public Step pointExpireStep() {
        return new StepBuilder("pointExpireStep", jobRepository)
            .<PointEarn, PointEarn>chunk(100)
            .transactionManager(transactionManager)
            .reader(expiredPointReader(null))
            .writer(pointExpireWriter())
            .build();
    }

    // Reader: 기준일 전에 만료된 적립 건 읽기
    @Bean
    @StepScope
    public MyBatisCursorItemReader<PointEarn> expiredPointReader(
        @Value("#{jobParameters['baseDate']}")
        LocalDate baseDate
    ) {
        return new MyBatisCursorItemReaderBuilder<PointEarn>()   // Builder 추가
            .sqlSessionFactory(sqlSessionFactory)
            .queryId("com.example.transaction.mapper.PointEarnMapper.findExpired")
            .parameterValues(Map.of("baseDate", baseDate))
            .build();
    }

    // Writer: 읽어 온 적립 건마다 소멸 처리
    @Bean
    public ItemWriter<PointEarn> pointExpireWriter() {
        return chunk -> chunk.forEach(pointService::expire);
    }
}
