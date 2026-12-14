package io.groo.damda.securities.service.dto;

import java.time.LocalDate;

/** 거래내역 한 페이지를 물을 때 넘기는 것 전부(4b). 커서의 뜻은 증권사가 정한다 — 해석하지 않고 넘긴다. */
public record TransactionQuery(String accountId, LocalDate from, LocalDate to, String cursor, int size) {
}
