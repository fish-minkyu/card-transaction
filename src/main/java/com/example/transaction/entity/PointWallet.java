package com.example.transaction.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 포인트 영역
// 포인트 지갑: 고객당 딱 한 행만 존재하는 잔액 요약 테이블
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PointWallet {
    private Long customerId;
    // 현재 사용가능한 총 포인트
    private Long balance;
    // 낙관적 락용 컬럼
    private Long version;

    public void use(long amount) {
        if (amount > balance) {
            throw new IllegalStateException("포인트 잔액이 부족합니다.");
        }

        this.balance -= amount;
    }

    public void earn(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("적립 포인트는 0보다 커야 합니다.");
        }

        this.balance += amount;
    }
}
