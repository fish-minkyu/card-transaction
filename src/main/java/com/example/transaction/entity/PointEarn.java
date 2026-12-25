package com.example.transaction.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

// 포인트 영역
// 포인트 적립 건: 적힙 한 번이 한 행
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PointEarn {
    private Long id;
    private Long customerId;
    private Long paymentId;
    // 최초 적립량
    private Long amount;
    // 현재 남은 양
    private Long remaining;
    // 포인트 만료일자
    private LocalDate expireAt;
    // 사용 가능, 전부 사용, 소멸, 회수
    private String status;

    // 포인트 차감
    public Long deduct(Long requested) {
        Long used = Math.min(remaining, requested);
        this.remaining -= used;
        if (this.remaining == 0) {
            this.status = "USED_UP";
        }

        return used;
    }

    // 취소 시 차감했던 만큼 되돌려 받기
    public void restore(long amount) {
        this.remaining += amount;
        this.status = "ACTIVE";
    }

    // 결제 취소로 이 적립 건을 회수, 회수한 양을 돌려줌
    public long revoke() {
        long revoked = this.remaining;
        this.remaining = 0L;
        this.status = "REVOKED";

        return revoked;
    }

    // 유효기간 만료로 소멸, 소멸한 양을 돌려줌
    public long expire() {
        long expired = this.remaining;
        this.remaining = 0L;
        this.status = PaymentStatus.EXPIRE.name();

        return expired;
    }
}
