package com.example.transaction.service;

import com.example.transaction.dto.PaymentRequest;
import com.example.transaction.dto.PaymentResult;
import com.example.transaction.entity.Card;
import com.example.transaction.entity.Payment;
import com.example.transaction.entity.PaymentStatus;
import com.example.transaction.mapper.CardMapper;
import com.example.transaction.mapper.MerchantMapper;
import com.example.transaction.mapper.PaymentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class PaymentService {
    private final CardMapper cardMapper;
    private final MerchantMapper merchantMapper;
    private final PaymentMapper paymentMapper;
    private final PointService pointService;

    @Transactional
    public PaymentResult approve(PaymentRequest request) {
        // 1. 조회 + 검증(나중에 람다로 바꿀 부분)
        Card card = cardMapper.findById(request.cardId());

        if (card == null) {
            throw new IllegalArgumentException("존재하지 않는 카드입니다.");
        }

        if (!"ACTIVE".equals(card.getStatus())) {
            throw new IllegalStateException("사용할 수 없는 카드입니다.");
        }

        // 2. 결제 저장
        Payment payment = Payment.builder()
            .cardId(card.getId())
            .merchantId(request.merchantId())
            .amount(request.amount())
            .pointUsed(request.pointToUse())
            .status("APPROVED")
            .approvedAt(LocalDateTime.now())
            .build();

        Long customerId = card.getCustmerId();

        // 3. 포인트 사용
        pointService.use(customerId, payment.getId(), request.pointToUse());

        // 4. 포인트 적립(카드로 낸 금액의 1%, 나중에 람다로 바꿀 부분)
        long charged = request.amount() - request.pointToUse();
        long pointEarned = charged / 100;

        pointService.earn(customerId, payment.getId(), pointEarned);

        // 5. 결과
        return PaymentResult.builder()
            .paymentId(payment.getId())
            .chargedAmount(charged)
            .pointUsed(request.pointToUse())
            .pointEarned(pointEarned)
            .build();
    }

    @Transactional
    public void cancel(Long paymentId) {
        // 1. 결제 조회 + 검증
        Payment payment = paymentMapper.findById(paymentId);
        if (payment == null) {
            throw new IllegalArgumentException("존재하지 않는 결제입니다.");
        }

        if (PaymentStatus.CANCELED.name().equals(payment.getStatus())) {
            throw new IllegalStateException("이미 취소된 결제입니다.");
        }

        // 2. 결제 상태 변경
        paymentMapper.updateStatus(paymentId, PaymentStatus.CANCELED.name());

        // 3. 포인트 처리(고객은 카트를 통해 찾음)
        Long customerId = cardMapper.findById(payment.getCardId()).getCustmerId();
        pointService.restore(customerId, paymentId);
        pointService.revoke(customerId, paymentId);
    }
}
