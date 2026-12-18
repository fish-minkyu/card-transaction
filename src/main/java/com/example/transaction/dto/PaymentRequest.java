package com.example.transaction.dto;

import lombok.Builder;

@Builder
public record PaymentRequest(
    Long cardId,
    Long merchantId,
    long amount,       // 결제 총액
    long pointToUse    // 그 중 포인트로 낼 금액
) {}
