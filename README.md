=# 카드 결제 · 포인트 · 정산 시스템

카드 결제 승인/취소 시 포인트를 사용·적립하고, 매일 배치로 가맹점 정산과 포인트 소멸을 처리하는 백엔드 토이 프로젝트입니다.

**트랜잭션, 람다, 프록시, 리플렉션, 배치**를 억지로 끼워 넣지 않고, 각 기술이 실제로 필요해지는 지점에 적용하는 것을 목표로 했습니다.

| 기술 | 이 프로젝트에서 해결한 문제 |
|---|---|
| 트랜잭션 | 결제와 포인트 처리가 따로 성공·실패하면 안 된다 |
| 람다 | 자주 바뀌는 검증 규칙·적립 정책을 결제 흐름에서 분리해야 한다 |
| 프록시 | 감사 로그 같은 부가 기능이 업무 코드를 오염시키면 안 된다 |
| 리플렉션 | 타입을 모르는 객체에서 민감 정보(카드번호)를 찾아 가려야 한다 |
| 배치 | 하루 단위 정산과 만료 포인트 소멸을 대량으로 처리해야 한다 |

---

## 기술 스택

- Java 17+
- Spring Boot 4 (Spring Web, Spring Batch 6, Spring AOP, Validation)
- MyBatis
- MySQL 8.4 (Docker)
- Lombok

---

## 전체 흐름

### 결제 승인

```
POST /payments
  → PaymentController
  → [AuditAspect]          프록시: 감사 로그 (카드번호 마스킹)
  → [트랜잭션 프록시]        트랜잭션 시작
  → PaymentService.approve()
      ├ 카드·가맹점 조회
      ├ PaymentValidator    람다: 검증 규칙 목록 실행
      ├ 결제 저장
      ├ PointService.use()  포인트 차감 (만료 임박순)
      ├ PointEarnPolicy     람다: 적립 포인트 계산
      └ PointService.earn() 포인트 적립
  → 트랜잭션 커밋 (중간 실패 시 전체 롤백)
```

### 결제 취소

```
POST /payments/{id}/cancel
  → PaymentService.cancel()
      ├ 결제 상태 CANCELED
      ├ PointService.restore()  사용했던 포인트를 원래 적립 건에 복원
      └ PointService.revoke()   이 결제로 적립된 포인트 회수
```

### 배치

```
POST /batch/settlement?date=YYYY-MM-DD    가맹점 정산
POST /batch/point-expire?date=YYYY-MM-DD  포인트 소멸
```

---

## 데이터 모델

```mermaid
erDiagram
  CUSTOMER ||--o{ CARD : owns
  CUSTOMER ||--|| POINT_WALLET : has
  CARD ||--o{ PAYMENT : pays
  MERCHANT ||--o{ PAYMENT : receives
  MERCHANT ||--o{ SETTLEMENT : settled
  PAYMENT ||--o| POINT_EARN : earns
  PAYMENT ||--o{ POINT_USE : uses
  POINT_USE ||--|{ POINT_USE_DETAIL : splits
  POINT_EARN ||--o{ POINT_USE_DETAIL : deducted
```

| 테이블 | 역할 |
|---|---|
| `customer` | 고객. 포인트는 카드가 아니라 고객 단위로 관리 |
| `card` | 카드. 상태(ACTIVE/SUSPENDED)로 결제 가능 여부 판단 |
| `merchant` | 가맹점. 가맹점별 수수료율 보유 |
| `payment` | 결제 승인 내역. 결제 총액과 포인트 사용액을 분리 저장 |
| `point_wallet` | 고객당 1행. 포인트 잔액 캐시이자 동시성 제어용 락 대상 |
| `point_earn` | 적립 건. 건마다 최초 적립량·남은 양·유효기간을 따로 관리 |
| `point_use` | 포인트 변동 이력 (USE / RESTORE / EXPIRE) |
| `point_use_detail` | "어느 적립 건에서 얼마 빠졌는지". 취소 시 정확한 복원에 사용 |
| `settlement` | 가맹점 일별 정산. `(merchant_id, settle_date)` 유니크 |

### 설계 포인트

- **포인트를 "잔액 하나"가 아닌 "적립 건 단위"로 관리**합니다. 적립 건마다 유효기간이 다르기 때문에, 합쳐버리면 언제 얼마가 소멸해야 하는지 알 수 없습니다.
- **`amount`(최초 적립량)는 불변, `remaining`(남은 양)만 변경**합니다. 이력은 수정하지 않고 쌓는다는 원칙입니다.
- **모든 적립 건의 `remaining` 합계 = 지갑 `balance`** 가 항상 성립해야 합니다.
- **`point_use_detail`** 덕분에 결제 취소 시 "A 적립 건에 1,000, B 적립 건에 200"처럼 원래 자리로 정확히 돌려줄 수 있습니다.

---

## 1. 트랜잭션

여러 DB 작업을 "전부 성공하거나 전부 취소"되는 하나의 단위로 묶는 기능입니다.

### 적용 위치

| 위치 | 내용 |
|---|---|
| `PaymentService.approve()` | `@Transactional`. 결제 저장 + 포인트 차감 + 적립을 하나로 묶음 |
| `PaymentService.cancel()` | `@Transactional`. 상태 변경 + 포인트 복원 + 회수를 하나로 묶음 |
| `PointService` | `@Transactional` **없음**. 호출한 쪽 트랜잭션에 합류(REQUIRED) |
| 배치 Step | `chunk(100)` + `transactionManager`. 100건마다 커밋 |
| `PointWalletMapper.findByCustomerIdForUpdate()` | `SELECT ... FOR UPDATE`. 지갑 행에 비관적 락 |

### 핵심 결정

**트랜잭션 경계는 `PaymentService`에만 둡니다.**
`PointService`는 스스로 트랜잭션을 열지 않고 부르는 쪽에 합류합니다. 그래서 결제 API에서는 `approve()`의 트랜잭션에, 배치에서는 chunk 트랜잭션에 합류하며, 같은 코드를 두 곳에서 재사용할 수 있습니다.

**롤백 예시**
포인트 잔액이 부족하면 `PointService.use()`에서 예외가 발생합니다. 이미 INSERT된 결제 기록까지 함께 롤백되어 "포인트는 안 빠졌는데 결제는 된" 상태가 생기지 않습니다.

**잔액을 바꾸는 모든 곳에서 지갑을 잠급니다.**
사용·적립·복원·회수·소멸 모두 `FOR UPDATE`로 지갑을 조회한 뒤 수정합니다. 같은 고객에게 동시에 요청이 들어와도 한쪽 변경이 덮어써지지 않습니다.

### 알아둔 주의점

- `@Transactional`은 기본적으로 **RuntimeException에서만 롤백**합니다. 체크 예외는 커밋되므로 필요 시 `rollbackFor`를 지정해야 합니다.
- **같은 클래스 안에서 자기 메서드를 호출하면 트랜잭션이 적용되지 않습니다** (self-invocation). 트랜잭션은 프록시를 통해 동작하는데, 내부 호출은 프록시를 거치지 않기 때문입니다.
- 합류한 트랜잭션 안에서 예외가 나면 바깥에서 예외를 삼켜도 커밋 시 `UnexpectedRollbackException`이 발생합니다.
- 테스트 클래스에 `@Transactional`을 붙이면 서비스가 테스트 트랜잭션에 합류해, 롤백이 실제로 일어나는지 검증할 수 없습니다.

---

## 2. 람다

메서드가 하나뿐인 인터페이스(함수형 인터페이스)를 클래스 없이 바로 구현하는 문법입니다.

### 적용 위치

| 위치 | 내용 |
|---|---|
| `policy.PaymentRule` | 검증 규칙 하나의 모양. `PaymentRule.of(조건, 메시지)`로 규칙 생성 |
| `policy.PaymentValidator` | 규칙 목록을 `List<PaymentRule>`로 보유, `forEach`로 순서대로 실행 |
| `policy.PointEarnPolicy` | 적립 포인트 계산 방식 |
| `policy.PolicyConfig` | 사용할 적립 정책을 람다로 정의해 빈으로 등록 |
| `SettlementJobConfig.settlementProcessor()` | `ItemProcessor`를 람다로 구현 (수수료 계산) |
| `PointExpireJobConfig.pointExpireWriter()` | `ItemWriter`를 람다로 구현, 메서드 참조 `pointService::expire` 사용 |
| `AuditAspect` | `map(MaskingUtil::toMaskedString)` 메서드 참조 |

### 왜 썼는가

`approve()`에는 잘 바뀌지 않는 **흐름**(조회 → 검증 → 저장 → 포인트 처리)과 자주 바뀌는 **규칙**(정지 카드 금지, 1% 적립)이 섞여 있었습니다. 규칙을 람다로 분리하면서,

| 상황 | 전 | 후 |
|---|---|---|
| 검증 규칙 추가 | `approve()`에 `if`문 추가 | `PaymentValidator` 목록에 한 줄 |
| 적립률 변경 | `approve()` 수정 | `PolicyConfig`의 람다만 수정 |

`approve()`에는 흐름만 남았습니다.

```java
// 검증 규칙: 목록에 한 줄씩
PaymentRule.of(ctx -> "ACTIVE".equals(ctx.card().getStatus()), "사용할 수 없는 카드입니다.")

// 적립 정책: 람다 하나로 교체 가능
@Bean
public PointEarnPolicy pointEarnPolicy() {
    return ctx -> ctx.chargedAmount() / 100;   // 기본 1%
}
```

---

## 3. 프록시

진짜 객체 앞에 대리 객체를 세워, 메서드 호출 앞뒤로 부가 기능을 끼워 넣는 기법입니다. 호출하는 쪽은 대리 객체인지 모릅니다.

### 적용 위치

| 위치 | 내용 |
|---|---|
| `audit.@Audited` | "이 메서드는 감사 대상"이라는 표시 |
| `audit.AuditAspect` | `@Around`로 `@Audited` 메서드를 감싸 시작·성공·실패 로그와 수행 시간 기록 |
| `PaymentService.approve()`, `cancel()` | `@Audited` 적용 |
| `@Transactional` | 스프링이 만든 프록시가 트랜잭션 시작·커밋·롤백 |
| MyBatis 매퍼 인터페이스 | 구현 클래스 없이 MyBatis가 만든 프록시가 XML의 SQL 실행 |

### 프록시 순서

```
컨트롤러 → [AuditAspect] → [트랜잭션 프록시] → PaymentService
```

`AuditAspect`에 `@Order(1)`을 지정해 트랜잭션 프록시보다 바깥에 두었습니다. 측정 시간에 커밋까지 포함되고, 실패 로그는 롤백이 끝난 뒤에 남습니다.

### 결과

`approve()`, `cancel()` 내부 코드는 한 줄도 바뀌지 않고, 어노테이션 하나로 감사 로그가 붙습니다.

```
[AUDIT] 시작 PaymentService.approve(..) args=[PaymentRequest{cardId=1, merchantId=1, amount=10000, pointToUse=1200}]
[AUDIT] 성공 PaymentService.approve(..) result=PaymentResult{paymentId=1, cardNumber=9410-****-****-0001, ...} (23ms)
```

---

## 4. 리플렉션

실행 중에 객체의 클래스, 필드, 어노테이션 정보를 들여다보고 값을 꺼내는 기능입니다. 타입을 미리 몰라도 동작하는 범용 코드를 만들 수 있습니다.

### 적용 위치

| 위치 | 내용 |
|---|---|
| `masking.@Masked` | 민감 필드 표시. `@Retention(RUNTIME)`이어야 실행 중에 읽을 수 있음 |
| `masking.MaskingUtil` | 아무 객체나 받아 `@Masked` 필드를 가린 문자열로 변환 |
| `PaymentResult.cardNumber`, `Card.cardNumber` | `@Masked` 적용 |
| `AuditAspect` | 인자와 결과를 로그에 남길 때 `MaskingUtil` 사용 |

### 왜 썼는가

감사 로그는 어떤 메서드의 어떤 타입이 들어올지 모릅니다. 클래스마다 마스킹 메서드를 만들 수 없기 때문에, 실행 중에 필드를 직접 훑어 `@Masked`가 붙은 것만 가리는 방식을 택했습니다.

```java
Class<?> clazz = obj.getClass();                      // 1. 무슨 클래스인지
for (Field field : clazz.getDeclaredFields()) {       // 2. 필드 목록
    field.setAccessible(true);                        // 3. private 접근 허용
    Object value = field.get(obj);                    // 4. 값 꺼내기
    if (field.isAnnotationPresent(Masked.class)) {    // 5. 표시가 있으면 가리기
        value = mask(value.toString());
    }
}
```

- 프로젝트 패키지 밖의 클래스(`Long`, `String` 등)는 필드를 훑지 않고 그대로 출력합니다.
- 가리는 것은 **로그 문자열**뿐이고, API 응답에는 원본 값이 그대로 나갑니다.

### 프레임워크 내부의 리플렉션

- MyBatis가 setter 없이 `private` 필드에 조회 결과를 채우는 것
- 스프링이 메서드에 `@Transactional`, `@Audited`가 붙었는지 확인하는 것

---

## 5. 배치

정해진 시점에 쌓인 데이터를 한꺼번에 처리합니다. Spring Batch의 **Reader → Processor → Writer** chunk 구조를 사용했습니다.

### 가맹점 정산 (`batch.SettlementJobConfig`)

| 단계 | 구현 | 내용 |
|---|---|---|
| Reader | `MyBatisCursorItemReader<DailySales>` | 그날 승인된 결제를 가맹점별로 합산 |
| Processor | 람다 | `BigDecimal`로 수수료 계산, 원 미만 버림 |
| Writer | `MyBatisBatchItemWriter<Settlement>` | `settlement`에 저장 |

- 취소된 결제는 제외하고, 포인트 사용분을 포함한 **결제 총액**을 기준으로 정산합니다 (포인트 비용은 카드사 부담).
- `INSERT ... ON DUPLICATE KEY UPDATE`로 같은 가맹점·날짜 정산이 중복 생성되지 않습니다.

### 포인트 소멸 (`batch.PointExpireJobConfig`)

| 단계 | 구현 | 내용 |
|---|---|---|
| Reader | `MyBatisCursorItemReader<PointEarn>` | 기준일 전에 만료된 적립 건 조회 |
| Processor | 없음 | |
| Writer | 람다 (`pointService::expire`) | 적립 건 소멸 + 소멸 이력 + 지갑 차감 |

- Writer가 `PointService.expire()`를 호출하고, 이 메서드는 chunk 트랜잭션에 합류합니다.
- **커서 Reader를 선택한 이유**: 읽은 행을 바로 `EXPIRED`로 바꾸기 때문에, OFFSET 기반 페이징 Reader를 쓰면 처리한 행이 조회 조건에서 빠지면서 다음 페이지가 당겨져 데이터를 건너뛰게 됩니다.

### 공통 설계

| 항목 | 내용 |
|---|---|
| chunk | 100건 단위 커밋. 실패 시 이미 커밋된 chunk는 유지 |
| `@StepScope` | 실행 시점에 `jobParameters`(정산일·기준일)를 받아 Reader/Processor 생성 |
| 중복 실행 방지 | Spring Batch JobInstance가 같은 파라미터로 성공한 Job의 재실행을 차단 |
| 재시작 | 실패한 Job은 `BATCH_` 메타 테이블의 기록을 바탕으로 실패 지점부터 이어서 실행 |
| 실행 방식 | `spring.batch.job.enabled: false`. API(`BatchController`)로 날짜를 지정해 수동 실행 |

---

## 패키지 구조

```
com.example.transaction
├── controller   PaymentController, BatchController, GlobalExceptionHandler
├── dto          PaymentRequest, PaymentResult
├── service      PaymentService, PointService
├── policy       PaymentContext, PaymentRule, PaymentValidator,
│                PointEarnPolicy, PolicyConfig
├── audit        @Audited, AuditAspect
├── masking      @Masked, MaskingUtil
├── batch        SettlementJobConfig, PointExpireJobConfig, DailySales
├── entity       Customer, Card, Merchant, Payment, PointWallet,
│                PointEarn, PointUse, PointUseDetail, Settlement
└── mapper       *Mapper (인터페이스) + resources/mapper/*.xml
```

| 계층 | 역할 |
|---|---|
| Controller | HTTP 요청을 DTO로 받아 서비스에 전달. 판단 로직 없음 |
| Service | 업무 흐름과 트랜잭션 경계 |
| Policy | 자주 바뀌는 규칙 (람다) |
| Mapper | SQL 실행만 담당. 판단 로직 없음 |
| Entity | DB 한 행. 자기 데이터에 대한 규칙 보유 (`PointWallet.use()`, `PointEarn.deduct()` 등) |

---

## API

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/payments` | 결제 승인 |
| POST | `/payments/{paymentId}/cancel` | 결제 취소 |
| POST | `/batch/settlement?date=YYYY-MM-DD` | 해당 날짜 가맹점 정산 |
| POST | `/batch/point-expire?date=YYYY-MM-DD` | 해당 날짜 기준 만료 포인트 소멸 |

```bash
curl -X POST http://localhost:8080/payments \
  -H "Content-Type: application/json" \
  -d '{"cardId":1,"merchantId":1,"amount":10000,"pointToUse":1200}'
```

```json
{"paymentId":1,"cardNumber":"9410-0000-0000-0001","chargedAmount":8800,"pointUsed":1200,"pointEarned":88}
```

검증 실패(정지 카드, 잔액 부족 등)는 `GlobalExceptionHandler`에서 400으로 응답합니다.

---

## 실행 방법

```bash
# MySQL 실행
docker run --name cardpoint-mysql -e MYSQL_ROOT_PASSWORD=root \
  -e MYSQL_DATABASE=cardpoint -p 3306:3306 -d mysql:8.4

# 이미 만든 컨테이너가 있다면
docker start cardpoint-mysql
```

애플리케이션 실행 시 `schema.sql`, `data.sql`이 테이블과 테스트 데이터를 다시 생성합니다.

| 테스트 데이터 | 용도 |
|---|---|
| 카드 4번 (SUSPENDED) | 결제 거절 확인 |
| 고객 1의 적립 건 3개 (유효기간 상이) | 만료 임박순 차감, 소멸 배치 확인 |
| 고객 3 (포인트 0) | 적립 확인 |
| 가맹점 3곳 (수수료율 상이) | 정산 수수료 계산 확인 |

---

## 알려진 한계와 개선 방향

| 항목 | 현재 | 개선 방향 |
|---|---|---|
| 적립 포인트를 이미 쓴 뒤 결제 취소 | 남은 양만 회수 | 다른 적립 건에서 차감하거나 취소 금액에서 상계 |
| 정산 후 결제 취소 | 정산 시점 승인 건만 합산 | 취소일 정산에서 차감 반영 |
| 결제 실패 이력 | 미구현 | `REQUIRES_NEW` 전파로 별도 트랜잭션에 실패 기록 |
| 동시성 제어 | 비관적 락 (`FOR UPDATE`) | `version` 컬럼 기반 낙관적 락 + 재시도와 비교 |
| 배치 실행 | 수동 API | `@Scheduled` 또는 외부 스케줄러, 운영 시 배치 전용 서버 분리 |
| 지갑 정합성 | 코드로 보장 | 지갑 잔액 = 적립 건 합계 검증 배치 추가 |

## 향후 작업

- [ ] 매퍼·서비스 단위 테스트
- [ ] 롤백 검증 테스트 (`@Transactional` 없는 테스트 클래스)
- [ ] 동시 결제 테스트 (`ExecutorService` + `CountDownLatch`)로 락 전략 비교
- [ ] 배치 재실행·재시작 동작 검증
