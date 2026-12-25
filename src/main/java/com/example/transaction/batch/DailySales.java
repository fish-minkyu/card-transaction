package com.example.transaction.batch;

import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Getter
@NoArgsConstructor
public class DailySales {
    private Long merchantId;
    private BigDecimal feeRate;
    private long totalAmount;
}
