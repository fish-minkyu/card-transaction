package com.example.transaction.policy;

import java.util.function.Predicate;

@FunctionalInterface
public interface PaymentRule {
    void check(PaymentContext ctx);

    // 조건과 메시지를 넘기면, 조건이 거짓일 때 예외를 던지는 규칙을 만들어 준다.
    static PaymentRule of(Predicate<PaymentContext> condition, String message) {
        return ctx -> {
            if (!condition.test(ctx)) {
                throw new IllegalStateException(message);
            }
        };
    }
}
