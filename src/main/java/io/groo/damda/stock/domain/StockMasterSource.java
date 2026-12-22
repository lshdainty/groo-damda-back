package io.groo.damda.stock.domain;

import io.groo.core.type.YNType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.SourceMatchStatus;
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

import java.time.LocalDate;
import java.util.Objects;

/**
 * 종목 마스터파일 원천 — 소스 레코드 1건 = 1행, 파일이 준 전 필드를 남긴다.
 *
 * <p><b>왜 따로 두는가</b> — 종목 마스터({@link StockMaster})는 두 소스(KIS · NH)를 합친 결과라 파일 필드를
 * 대부분 버린다(KIS 국내 73필드 중 4 · NH 해외 22필드 중 9). 소스끼리 어떻게 맞는지 다시 판단하거나 버린 필드가
 * 필요해질 때마다 파일을 다시 받아 대조할 수는 없다. 그래서 원천을 그대로 쌓고, 종목 마스터와의 대응
 * ({@code stockMasterRowId} · {@code matchStatus})을 함께 기록한다.
 *
 * <p>유니크 키는 (source, master_file, source_market, source_symbol). 지우지 않는다 — 파일에서 사라지면
 * {@code isActive = N} 으로만 바꾼다.
 *
 * <p>종목 마스터는 이 원천에서 파생된다(원천 → 대사 → 마스터, {@code StockMasterDeriver}).
 */
@Entity
@Table(name = "stock_master_source")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMasterSource extends AuditingFieldsWithIp {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 10)
    private MasterSource source;

    @Enumerated(EnumType.STRING)
    @Column(name = "master_file", nullable = false, length = 20)
    private MasterFile masterFile;

    @Column(name = "source_market", nullable = false, length = 10)
    private String sourceMarket;

    @Column(name = "source_symbol", nullable = false, length = 20)
    private String sourceSymbol;

    /** 소스 간 대사용으로 정규화한 심볼 — KIS 표기 기준(KIS 국내 Q 접두사 제거, NH 미국 {@code BRK.B} → {@code BRK/B}). */
    @Column(name = "match_symbol", nullable = false, length = 20)
    private String matchSymbol;

    @Column(name = "standard_code", length = 12)
    private String standardCode;

    @Column(name = "name_kr", length = 100)
    private String nameKr;

    @Column(name = "name_en", length = 100)
    private String nameEn;

    @Column(name = "source_type", length = 10)
    private String sourceType;

    @Column(name = "currency", length = 10)
    private String currency;

    /** 전 필드 {이름: 값} JSON — 파일 선언 순서. */
    @Column(name = "payload", nullable = false, columnDefinition = "LONGTEXT")
    private String payload;

    /** 승격 칸 + payload 의 SHA-256(hex). 값이 같으면 행을 건드리지 않는다. */
    @Column(name = "payload_hash", nullable = false, length = 64)
    private String payloadHash;

    /** 대응하는 종목 마스터 행. MATCHED 일 때만 값이 있다. */
    @Column(name = "stock_master_row_id")
    private Long stockMasterRowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_status", nullable = false, length = 10)
    private SourceMatchStatus matchStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_active", nullable = false, length = 1)
    private YNType isActive;

    /** 이 레코드가 파일에 마지막으로 있었던 날 [serviceClock] — 동기화 시점의 Asia/Seoul 날짜. */
    @Column(name = "last_seen_date", nullable = false)
    private LocalDate lastSeenDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_deleted", nullable = false, length = 1)
    private YNType isDeleted;

    public static StockMasterSource create(MasterFile file, SourceRecord record, String matchSymbol,
                                           String payloadJson, String payloadHash,
                                           Long stockMasterRowId, SourceMatchStatus matchStatus, LocalDate today) {
        StockMasterSource source = new StockMasterSource();
        source.source = file.getSource();
        source.masterFile = file;
        source.sourceMarket = record.sourceMarket();
        source.sourceSymbol = record.sourceSymbol();
        source.copyValues(record, payloadJson, payloadHash);
        source.matchSymbol = matchSymbol;
        source.stockMasterRowId = stockMasterRowId;
        source.matchStatus = matchStatus;
        source.isActive = YNType.Y;
        source.lastSeenDate = today;
        source.isDeleted = YNType.N;
        return source;
    }

    /**
     * 오늘 파일 값과 대사 결과로 맞춘다. 실제로 달라진 게 있을 때만 true — 변경 없는 수만 행의 수정 이력이
     * 매일 갱신되지 않게 한다. 달라졌으면 {@code lastSeenDate} 도 함께 오늘로 올린다
     * (안 달라진 행은 리포지토리가 한 문장으로 올린다).
     */
    public boolean refresh(SourceRecord record, String matchSymbol, String payloadJson, String payloadHash,
                           Long stockMasterRowId, SourceMatchStatus matchStatus, LocalDate today) {
        boolean changed = false;
        if (!Objects.equals(this.payloadHash, payloadHash)) {
            copyValues(record, payloadJson, payloadHash);
            changed = true;
        }
        if (!Objects.equals(this.matchSymbol, matchSymbol)) {
            this.matchSymbol = matchSymbol;
            changed = true;
        }
        if (this.matchStatus != matchStatus || !Objects.equals(this.stockMasterRowId, stockMasterRowId)) {
            this.matchStatus = matchStatus;
            this.stockMasterRowId = stockMasterRowId;
            changed = true;
        }
        // 파일에 다시 나타난 레코드는 되살린다.
        if (this.isActive != YNType.Y) {
            this.isActive = YNType.Y;
            changed = true;
        }
        if (changed) {
            this.lastSeenDate = today;
        }
        return changed;
    }

    /** 오늘 파일에 없는 레코드. 지우지 않는다 — 언제까지 있었는지는 {@code lastSeenDate} 가 말한다. */
    public void deactivate() {
        this.isActive = YNType.N;
    }

    public boolean isActive() {
        return YNType.Y == this.isActive;
    }

    public boolean isDeleted() {
        return YNType.Y == this.isDeleted;
    }

    private void copyValues(SourceRecord record, String payloadJson, String payloadHash) {
        this.standardCode = record.standardCode();
        this.nameKr = record.nameKr();
        this.nameEn = record.nameEn();
        this.sourceType = record.sourceType();
        this.currency = record.currency();
        this.payload = payloadJson;
        this.payloadHash = payloadHash;
    }
}
