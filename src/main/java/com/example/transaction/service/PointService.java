package com.example.transaction.service;

import com.example.transaction.entity.*;
import com.example.transaction.mapper.PointEarnMapper;
import com.example.transaction.mapper.PointUseDetailMapper;
import com.example.transaction.mapper.PointUseMapper;
import com.example.transaction.mapper.PointWalletMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PointService {
    private final PointWalletMapper pointWalletMapper;
    private final PointEarnMapper pointEarnMapper;
    private final PointUseMapper pointUseMapper;
    private final PointUseDetailMapper pointUseDetailMapper;

    public void use(Long customerId, Long paymentId, Long pointAmount) {
        // 포인트를 쓰지 않는 결제면 호출이 불필요하다.
        if (pointAmount == 0) return;

        // 1. 지갑 잠그고 조회 -> 잔액 부족하면 예외
        PointWallet wallet = pointWalletMapper.findByCustomerId(customerId);
        wallet.use(pointAmount);

        // 2. 사용 이력 저장(상세에 넣을 pointUse id를 먼저 받기 위)
        PointUse pointUse = PointUse.builder()
                            .customerId(customerId)
                            .paymentId(paymentId)
                            .amount(pointAmount)
                            .type("USE")
                            .createdAt(LocalDate.now())
                            .build();
        pointUseMapper.insert(pointUse);

        // 3. 사용 가능한 적립 건을 만료 임박순으로 조회
        List<PointEarn> earns = pointEarnMapper.findUsableByCustomerId(customerId, LocalDate.now());

        // 4. 조회한 순서대로 차감 + 상세 저장
        Long left = pointAmount;
        for (PointEarn earn : earns) {
            if (left == 0) break;

            // 이 적립 건에서 실제로 뺀 양
            long used = earn.deduct(left);
            // DB에 반영
            pointEarnMapper.updateRemaining(earn);

            PointUseDetail detail = PointUseDetail.builder()
                .pointUseId(pointUse.getId())
                .pointEarnId(earn.getId())
                .amount(used)
                .build();
            pointUseDetailMapper.insert(detail);

            left -= used;
        }

        // 적립 건을 다 돌았는데도 모자르면 데이터가 어긋난 것
        if (left > 0)
            throw new IllegalStateException("지갑 잔액과 적립 내역이 일치하지 않습니다.");

        // 5. 지갑 잔액 DB에 반영
        pointWalletMapper.updateBalance(wallet);
    }

    /*
    * 적립건 한 줄 추가 + 지갑 잔액 늘리기
    * */
    public void earn(Long customerId, Long paymentId, Long pointAmount) {
        if (pointAmount == 0) return;

        // 1. 적립 건 생성(유효기간은 오늘부터 1년)
        PointEarn earn = PointEarn.builder()
            .customerId(customerId)
            .paymentId(paymentId)
            .amount(pointAmount)
            .remaining(pointAmount) // 처음엔 적립한 양 그대로 남아 있다.
            .expireAt(LocalDate.now().plusYears(1))
            .status("ACTIVE")
            .build();

        // 2. 지갑 잠그고 조회 -> 잔액 증가 -> DB 반영
        PointWallet wallet = pointWalletMapper.findByCustomerIdForUpdate(customerId);
        wallet.earn(pointAmount);
        pointWalletMapper.updateBalance(wallet);
    }

    /*
     * 결제에서 사용했던 포인트를 원래 적립 건들에 돌려준다.
     * */
    public void restore(Long customerId, Long paymentId) {
        // 1. 이 결제의 사용 이력 찾기 -> 없으면 포인트를 안 쓴 결제
        PointUse used = pointUseMapper.findByPaymentIdAndType(paymentId, PaymentStatus.USE.name());
        if (used == null) {
            return;
        }

        // 2. 상세를 읽어서 각 적립 건에 되돌리기
        List<PointUseDetail> details = pointUseDetailMapper.findByPointUseId(used.getId());
        for (PointUseDetail detail : details) {
            PointEarn earn = pointEarnMapper.findById(detail.getPointEarnId());
            earn.restore(detail.getAmount());
            pointEarnMapper.updateRemaining(earn);
        }

        // 3. 복원 이력 남기기
        pointUseMapper.insert(PointUse.builder()
                .customerId(used.getCustomerId())
                .paymentId(used.getPaymentId())
                .amount(used.getAmount())
                .type(PaymentStatus.RESTORE.name())
                .createdAt(LocalDate.now())
            .build());

        // 4. 지갑 잔액 늘리기
        PointWallet wallet = pointWalletMapper.findByCustomerIdForUpdate(customerId);
        wallet.earn(used.getAmount());
        pointWalletMapper.updateBalance(wallet);
    }

    /*
     * 결제로 받았던 적립 포인트를 회수한다.
     * */
    public void revoke(Long customerId, Long paymentId) {
        // 1. 이 결제로 생긴 적립 건 찾기 -> 없으면 적립이 없던 결제
        PointEarn earn = pointEarnMapper.findByPaymentId(paymentId);
        if (earn == null) {
            return;
        }

        // 2. 남은 만큼 회수
        long revoked = earn.revoke();
        pointEarnMapper.updateRemaining(earn);

        // 3. 지갑 잔액 줄이기
        if (revoked > 0) {
            PointWallet wallet = pointWalletMapper.findByCustomerIdForUpdate(customerId);
            wallet.use(revoked);
            pointWalletMapper.updateBalance(wallet);
        }
    }

    // 만료된 적립 건 하나를 소멸 처리
    public void expire(PointEarn earn) {
        // 1. 적립 건 소멸
        long expired = earn.expire();
        if (expired == 0) {
            return;
        }

        // 2. 소멸 이력(결제와 무관하니 paymentId는 null)
        PointUse pointUse = PointUse.builder()
            .customerId(earn.getCustomerId())
            .paymentId(null)
            .amount(expired)
            .type(PaymentStatus.EXPIRE.name())
            .createdAt(LocalDate.now())
            .build();
        pointUseMapper.insert(pointUse);

        pointUseDetailMapper.insert(PointUseDetail.builder()
            .pointUseId(pointUse.getId())
            .pointEarnId(earn.getId())
            .amount(expired)
            .build());

        // 3. 지갑 잔액 차감
        PointWallet wallet = pointWalletMapper.findByCustomerIdForUpdate(earn.getCustomerId());
        wallet.use(expired);
        pointWalletMapper.updateBalance(wallet);
    }
}
