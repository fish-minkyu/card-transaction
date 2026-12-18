package com.example.transaction.policy;

import com.example.transaction.dto.PaymentRequest;
import com.example.transaction.entity.Card;
import com.example.transaction.entity.Merchant;

/*
* 규칙들이 판단에 쓸 재료 묶음(카드, 가맹점, 요청)
* */
public record PaymentContext(Card card, Merchant merchant, PaymentRequest request) {
    // 카드로 실제 청구되는 금액 (적립 기준)
    public long chargedAmount() {
        return request.amount() - request.pointToUse();
    }
}
