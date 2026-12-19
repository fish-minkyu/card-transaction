package com.example.transaction.service;

import com.example.transaction.audit.Audited;
import com.example.transaction.dto.PaymentRequest;
import com.example.transaction.dto.PaymentResult;
import com.example.transaction.entity.Card;
import com.example.transaction.entity.Merchant;
import com.example.transaction.entity.Payment;
import com.example.transaction.entity.PaymentStatus;
import com.example.transaction.mapper.CardMapper;
import com.example.transaction.mapper.MerchantMapper;
import com.example.transaction.mapper.PaymentMapper;
import com.example.transaction.policy.PaymentContext;
import com.example.transaction.policy.PaymentValidator;
import com.example.transaction.policy.PointEarnPolicy;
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
    private final PaymentValidator paymentValidator;
    private final PointEarnPolicy pointEarnPolicy;

    @Audited
    @Transactional
    public PaymentResult approve(PaymentRequest request) {
        // 1. 조회 + 검증
        Card card = cardMapper.findById(request.cardId());
        Merchant merchant = merchantMapper.findById(request.merchantId());
        if (card == null || merchant == null) {
            throw new IllegalArgumentException("카드 또는 가맹점이 존재하지 않습니다.");
        }

        // 2. 검증 -> 규칙 목록에 맡김
        PaymentContext ctx = new PaymentContext(card, merchant, request);
        paymentValidator.validate(ctx);

        // 3. 결제 저장
        Payment payment = Payment.builder()
            .cardId(card.getId())
            .merchantId(request.merchantId())
            .amount(request.amount())
            .pointUsed(request.pointToUse())
            .status("APPROVED")
            .approvedAt(LocalDateTime.now())
            .build();
        paymentMapper.insert(payment);

        // 4. 포인트 사용
        Long customerId = card.getCustmerId();
        pointService.use(customerId, payment.getId(), request.pointToUse());

        // 5. 포인트 적립(카드로 낸 금액의 1%, 나중에 람다로 바꿀 부분)
       long pointEarned = pointEarnPolicy.calculate(ctx);
       pointService.earn(customerId, payment.getId(), pointEarned);

       return new PaymentResult(
           payment.getId()
           , card.getCardNumber()
           , ctx.chargedAmount()
           , request.pointToUse()
           , pointEarned
       );
    }

    @Audited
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
