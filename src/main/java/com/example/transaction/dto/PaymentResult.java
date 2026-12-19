package com.example.transaction.dto;

import com.example.transaction.masking.Masked;
import lombok.Builder;

@Builder
public record PaymentResult(
    Long paymentId,
    @Masked String cardNumber,
    long chargedAmount,  // 실제 카드로 청구되는 금액
    long pointUsed,
    long pointEarned
) {}
