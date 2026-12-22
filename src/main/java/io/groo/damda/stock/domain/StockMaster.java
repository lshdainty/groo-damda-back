package io.groo.damda.stock.domain;

import io.groo.core.type.YNType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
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
import org.hibernate.annotations.DynamicUpdate;

import java.util.Objects;

/**
 * 주식 종목 마스터. 마스터파일(KIS · NH) 원천에서 매일 파생한다(원천 → 대사 → 마스터).
 *
 * <p>(market, symbol) 이 유니크 키다. 국내 005930 과 상해 600519 처럼 6자리 숫자 코드가
 * 시장 간 겹치므로 심볼 단독으로는 종목을 특정할 수 없다.
 *
 * <p>행은 {@link #derive} 로 만들고 {@link #applyDerived} 로 고친다 — 칸마다 정본 소스가 따로 있다({@code ListingPlanner}).
 *
 * <p>{@link DynamicUpdate} — 실제로 바뀐 칸만 UPDATE 에 싣는다.
 */
@Entity
@Table(name = "stock_master")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMaster extends AuditingFieldsWithIp {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Column(name = "country_code", nullable = false, length = 2)
    private String countryCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "market_code", nullable = false, length = 10)
    private StockMarket marketCode;

    @Column(name = "symbol", nullable = false, length = 20)
    private String symbol;

    @Column(name = "standard_code", length = 12)
    private String standardCode;

    @Column(name = "name_kr", nullable = false, length = 100)
    private String nameKr;

    @Column(name = "name_en", length = 100)
    private String nameEn;

    @Enumerated(EnumType.STRING)
    @Column(name = "security_type", nullable = false, length = 10)
    private StockSecurityType securityType;

    @Column(name = "currency", nullable = false, length = 10)
    private String currency;

    /** 거래소 — 미국은 NASDAQ · NYSE · NYSE_AMERICAN · CBOE · OTC · TXSE(NH 거래소 기준, 없으면 KIS), 그 밖은 시장코드와 같은 값. */
    @Column(name = "exchange_code", length = 20)
    private String exchangeCode;

    /** 한글명 출처 — {@code KIS} · {@code NH} · {@code EN}(한글명이 없어 영문명으로 채움). */
    @Column(name = "name_source", length = 10)
    private String nameSource;

    /** NXT(넥스트레이드) 거래 가능 여부. 나무 국내시세 market_cd(KRX/NXT/UNT) 판단 근거. */
    @Enumerated(EnumType.STRING)
    @Column(name = "nxt_tradable", length = 1)
    private YNType nxtTradable;

    /** 가격 소수점 자릿수. 없으면 화면이 반올림을 틀린다(미국 4 / 중국 2 / 일본 0~1). */
    @Column(name = "price_decimals")
    private Integer priceDecimals;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_active", nullable = false, length = 1)
    private YNType isActive;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_deleted", nullable = false, length = 1)
    private YNType isDeleted;

    /** 원천에서 정한 값으로 새 행을 만든다. */
    public static StockMaster derive(StockMasterValues values) {
        StockMaster stock = new StockMaster();
        stock.countryCode = values.market().getCountryCode();
        stock.marketCode = values.market();
        stock.symbol = values.symbol();
        stock.isActive = YNType.Y;
        stock.isDeleted = YNType.N;
        stock.applyDerived(values);
        return stock;
    }

    /**
     * 칸별 정본 값으로 맞춘다. 실제로 달라진 칸만 바꾸고, 하나라도 바뀌었으면 true — 변경 없는 3만여 행의 수정 이력이
     * 매일 갱신되는 것을 막는다.
     *
     * <p>시장 · 심볼은 행의 키라 바꾸지 않는다. 정본이 null 이면 null 로 맞춘다 — 소스가 값을 그만 주면 옛 값이 남지 않게.
     */
    public boolean applyDerived(StockMasterValues values) {
        boolean changed = false;
        if (!Objects.equals(this.standardCode, values.standardCode())) {
            this.standardCode = values.standardCode();
            changed = true;
        }
        if (!Objects.equals(this.nameKr, values.nameKr())) {
            this.nameKr = values.nameKr();
            changed = true;
        }
        if (!Objects.equals(this.nameSource, values.nameSource())) {
            this.nameSource = values.nameSource();
            changed = true;
        }
        if (!Objects.equals(this.nameEn, values.nameEn())) {
            this.nameEn = values.nameEn();
            changed = true;
        }
        if (this.securityType != values.securityType()) {
            this.securityType = values.securityType();
            changed = true;
        }
        if (!Objects.equals(this.currency, values.currency())) {
            this.currency = values.currency();
            changed = true;
        }
        if (!Objects.equals(this.exchangeCode, values.exchangeCode())) {
            this.exchangeCode = values.exchangeCode();
            changed = true;
        }
        if (!Objects.equals(this.priceDecimals, values.priceDecimals())) {
            this.priceDecimals = values.priceDecimals();
            changed = true;
        }
        if (this.nxtTradable != values.nxtTradable()) {
            this.nxtTradable = values.nxtTradable();
            changed = true;
        }
        // 원천에 다시 나타난 종목(재상장 · 일시 누락)은 되살린다.
        if (this.isActive != YNType.Y) {
            this.isActive = YNType.Y;
            changed = true;
        }
        return changed;
    }

    /** 마스터파일에서 사라진 종목(상장폐지 추정). 자산 연결이 남아 있을 수 있어 행은 지우지 않는다. */
    public void deactivate() {
        this.isActive = YNType.N;
    }

    public boolean isActive() {
        return YNType.Y == this.isActive;
    }

    public boolean isDeleted() {
        return YNType.Y == this.isDeleted;
    }
}
