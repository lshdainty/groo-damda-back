package io.groo.damda.stock.domain;

import io.groo.core.type.YNType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import io.groo.damda.stock.type.StockMasterAdminRequestStatus;
import io.groo.damda.stock.type.StockMasterAdminRequestType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 종목 마스터 관리자 요청 — 카드 수집기가 보류 승인 · 버리기를 넣는 1건 = 1행. 백엔드는 집어서 처리 결과만 고친다.
 *
 * <p>수집기가 쓰는 칸({@code request_type} · {@code hold_row_id} · {@code market_code} · 요청자 · 메모)은 문자열 그대로 읽는다 —
 * 모르는 값이 들어와도 행을 읽다가 터지지 않고 REJECTED 로 닫을 수 있게. 상태는 백엔드만 쓰므로 enum 이다.
 *
 * <p>DB 의 {@code pending_slot} 생성 칸(PENDING · PROCESSING 이면 market_code)에 유니크 키가 걸려 시장당 열린 요청은 하나뿐이다.
 * 그 칸은 DB 가 계산하므로 매핑하지 않는다. {@code result_message} 는 수집기 화면에 그대로 나가는 사람이 읽는 한 줄이다 —
 * 예외 메시지 · 스택 · SQL 은 넣지 않는다. 시각은 전부 [UTC].
 */
@Entity
@Table(name = "stock_master_admin_request")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMasterAdminRequest extends AuditingFieldsWithIp {

    /** {@code result_message} 칸 길이. */
    public static final int RESULT_MESSAGE_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    /** 요청 종류 원문 — {@link #type()} 이 가린다. */
    @Column(name = "request_type", nullable = false, length = 10)
    private String requestType;

    @Column(name = "hold_row_id")
    private Long holdRowId;

    /** 보류의 시장 코드 원문. */
    @Column(name = "market_code", nullable = false, length = 10)
    private String marketCode;

    /** 요청한 관리자의 SSO userNo. */
    @Column(name = "requester_sso_user_no", nullable = false)
    private Long requesterSsoUserNo;

    @Column(name = "requester_name", nullable = false, length = 50)
    private String requesterName;

    @Column(name = "memo", nullable = false, length = 500)
    private String memo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private StockMasterAdminRequestStatus status;

    /** 집은 시각 [UTC]. */
    @Column(name = "picked_at")
    private LocalDateTime pickedAt;

    /** 처리를 끝낸 시각 [UTC]. */
    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @Column(name = "result_message", length = RESULT_MESSAGE_LENGTH)
    private String resultMessage;

    /** 승인을 처리한 동기화 회차. */
    @Column(name = "run_row_id")
    private Long runRowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_deleted", nullable = false, length = 1)
    private YNType isDeleted;

    /** 수집기가 넣는 모양 그대로의 대기 요청 — 테스트 · 도구용(운영에서 백엔드는 요청을 만들지 않는다). */
    public static StockMasterAdminRequest pending(String requestType, Long holdRowId, String marketCode,
                                                  Long requesterSsoUserNo, String requesterName, String memo) {
        StockMasterAdminRequest request = new StockMasterAdminRequest();
        request.requestType = requestType;
        request.holdRowId = holdRowId;
        request.marketCode = marketCode;
        request.requesterSsoUserNo = requesterSsoUserNo;
        request.requesterName = requesterName;
        request.memo = memo;
        request.status = StockMasterAdminRequestStatus.PENDING;
        request.isDeleted = YNType.N;
        return request;
    }

    /** 요청 종류. 모르는 값이면 비어 있다. */
    public Optional<StockMasterAdminRequestType> type() {
        return StockMasterAdminRequestType.parse(requestType);
    }

    /** 처리를 끝낸다 — DONE · REJECTED · EXPIRED · FAILED 와 사람이 읽는 한 줄. */
    public void finish(StockMasterAdminRequestStatus status, String message, Long runRowId, LocalDateTime now) {
        this.status = status;
        this.resultMessage = message == null || message.length() <= RESULT_MESSAGE_LENGTH
            ? message : message.substring(0, RESULT_MESSAGE_LENGTH);
        this.runRowId = runRowId;
        this.processedAt = now;
    }
}
