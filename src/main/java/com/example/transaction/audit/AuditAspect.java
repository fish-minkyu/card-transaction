package com.example.transaction.audit;

import com.example.transaction.masking.MaskingUtil;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.aspectj.lang.annotation.Aspect;

import java.util.Arrays;
import java.util.List;

@Slf4j
@Aspect // 이 클래스는 다른 메서드를 감싸는 비서다.
@Component // Spring bean으로 등록해야 스프링이 이 비서를 쓴다.
@Order(1)
public class AuditAspect {
    // @Around("@annotation(...)")
    // : @Audited가 붙은 메서드를 앞뒤로 감싸라.
    @Around("@annotation(com.example.transaction.audit.Audited)")
    public Object audit(
        // ProceedingJoinPoint
        // : 지금 감싸고 있는 메서드의 정보다.
        ProceedingJoinPoint joinPoint
    ) throws Throwable {
        String method = joinPoint.getSignature().toShortString();

        List<String> args = Arrays.stream(joinPoint.getArgs())
            .map(MaskingUtil::toMaskedString)
            .toList();

        log.info("[AUDIT] 시작 {} args={}", method, args);

        long start = System.currentTimeMillis();

        try {
            // 진짜 메서드 실행
            // Ex. approve()가 실행되는 곳
            Object result = joinPoint.proceed();
            log.info("[AUDIT] 성공 {} result={} ({}ms)",
                method,
                MaskingUtil.toMaskedString(result),
                System.currentTimeMillis() - start
            );

            return result;
        } catch (Throwable e) {
            log.info("[AUDIT] 실패 {} error={} ({}ms)",
                method, e.getMessage(), System.currentTimeMillis() - start);

            throw e; // 삼키지 말고 다시 던진다.
        }
    }
}
