package com.example.transaction.policy;

import com.example.transaction.entity.PaymentStatus;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class PaymentValidator {

    private final List<PaymentRule> rules = List.of(
        PaymentRule.of(ctx
          -> PaymentStatus.ACTIVE.name().equals(ctx.card().getStatus()),
          "사용할 수 없는 카드입니다."),
        PaymentRule.of(ctx
                -> ctx.request().amount() > 0,
            "결제 금액은 0보다 커야 합니다."),
        PaymentRule.of(ctx
                -> ctx.request().pointToUse() >= 0,
            "사용 포인트는 음수일 수 없습니다."),
        PaymentRule.of(ctx
                -> ctx.request().pointToUse() <= ctx.request().amount(),
            "사용 포인트가 결제 금액보다 클 수 없습니다.")
    );

    public void validate(PaymentContext ctx) {
        // 목록의 규칙 하나하나에 대해 check(ctx)를 실행하라는 뜻
        rules.forEach(rule -> rule.check(ctx));
    }
}
