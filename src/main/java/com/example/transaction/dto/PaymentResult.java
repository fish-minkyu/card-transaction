package com.example.transaction.dto;

import lombok.Builder;

@Builder
public record PaymentResult(
    Long paymentId,
    long chargedAmount,  // 실제 카드로 청구되는 금액
    long pointUsed,
    long pointEarned
) {}
