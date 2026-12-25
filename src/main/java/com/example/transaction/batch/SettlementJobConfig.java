package com.example.transaction.batch;

import com.example.transaction.entity.Settlement;
import lombok.RequiredArgsConstructor;

import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.batch.MyBatisBatchItemWriter;
import org.mybatis.spring.batch.MyBatisCursorItemReader;
import org.mybatis.spring.batch.builder.MyBatisBatchItemWriterBuilder;
import org.mybatis.spring.batch.builder.MyBatisCursorItemReaderBuilder;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Map;

@Configuration
@RequiredArgsConstructor
public class SettlementJobConfig {
    // 배치의 작업 일지
    // : 배치가 실행될 때마다 "무슨 Job을, 어떤 파라미터로, 언제 돌렸고, 어디까지 처리했고, 성공했는지"를 DB에 기록하는 객체
    private final JobRepository jobRepository;
    // 트랜잭션 담당자
    // : 트랜잭션을 실제로 시작하고, 커밋하고, 롤백하는 객체
    private final PlatformTransactionManager transactionManager;
    // MyBatis의 본체
    // : MyBatis가 DB와 대화할 창구(SqlSession)을 만들어 주는 공장이다.
    // (application.yml에 적었던 MyBatis 설정이 전부 들어있다.)
    private final SqlSessionFactory sqlSessionFactory;

    private static final String NAMESPACE =  "com.example.transaction.mapper.SettlementMapper";

    // ── Job: 작업 지시서 ──
    @Bean
    public Job settlementJob() {
        return new JobBuilder("settlementJob", jobRepository)
            .start(settlementStep())
            .build();
    }
    // ── Step: 공정 하나 ──
    @Bean
    public Step settlementStep() {
        return new StepBuilder("settlementStep", jobRepository)
            // <Processor의 입력, 출력>
            .<DailySales, Settlement>chunk(100)
            .transactionManager(transactionManager)
            .reader(dailySalesReader(null)) // DailySales 읽기
            .processor(settlementProcessor(null))
            .writer(settlementWriter()) // Settlement를 저장
            .build();
    }

    // ── Reader: 그날 매출을 가맹점별로 읽기 ──
    @Bean
    @StepScope // 빈 생성을 Step이 실제로 실행되는 순간까지 미룬다.
    public MyBatisCursorItemReader<DailySales> dailySalesReader(
        @Value("#{jobParameter['settleDate']}")
        LocalDate settleDate
    ) {
        return new MyBatisCursorItemReaderBuilder<DailySales>()
            .sqlSessionFactory(sqlSessionFactory)
            .queryId(NAMESPACE + ".findDailySales")
            .parameterValues(Map.of(
                "from", settleDate.atStartOfDay(),
                "to", settleDate.plusDays(1).atStartOfDay()))
            .build();
    }

    // ── Processor: 수수료 계산 ──
    @Bean
    @StepScope
    public ItemProcessor<DailySales, Settlement> settlementProcessor(
        @Value("#{jobParameters['settleDate']}")
        LocalDate settleDate
    ) {
        return sales -> {
            long fee = sales.getFeeRate()
                .multiply(BigDecimal.valueOf(sales.getTotalAmount()))
                .setScale(0, RoundingMode.DOWN)
                .longValue();

            return Settlement.builder()
                .merchantId(sales.getMerchantId())
                .settleDate(settleDate)
                .totalAmount(sales.getTotalAmount())
                .fee(fee)
                .netAmount(sales.getTotalAmount() - fee)
                .build();
        };
    }

    // ── Writer: settlement 테이블에 저장 ──
    @Bean
    public MyBatisBatchItemWriter<Settlement> settlementWriter() {
        return new MyBatisBatchItemWriterBuilder<Settlement>()
            .sqlSessionFactory(sqlSessionFactory)
            .statementId(NAMESPACE + ".insert")
            .assertUpdates(false)
            .build();
    }

}
