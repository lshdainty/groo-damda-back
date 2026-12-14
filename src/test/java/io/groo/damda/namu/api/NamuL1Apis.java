package io.groo.damda.namu.api;

import io.groo.damda.namu.client.NamuHttpClient;

/**
 * 시험용 — 나무 L1 API 여섯 개를 한 {@link NamuHttpClient} 위에 세운다. 운영에선 스프링이 같은 일을 한다.
 */
public record NamuL1Apis(NamuCommonApi common,
                         NamuKrStockInquiryApi krInquiry,
                         NamuKrStockQuoteApi krQuote,
                         NamuGbStockInquiryApi gbInquiry,
                         NamuGbStockQuoteApi gbQuote,
                         NamuKrGoldApi gold) {

    public static NamuL1Apis of(NamuHttpClient client) {
        return new NamuL1Apis(new NamuCommonApi(client), new NamuKrStockInquiryApi(client),
            new NamuKrStockQuoteApi(client), new NamuGbStockInquiryApi(client), new NamuGbStockQuoteApi(client),
            new NamuKrGoldApi(client));
    }
}
