package com.example.transaction.policy;

@FunctionalInterface
public interface PointEarnPolicy {
    long calculate(PaymentContext ctx);
}
