package com.triagedeck.invest.provider;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.invest.config.InvestProperties;

class EastmoneyQuoteAdapterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EastmoneyQuoteAdapter adapter = new EastmoneyQuoteAdapter(objectMapper, new InvestProperties());

    @Test
    void should_parse_a_stock_index_and_etf() throws Exception {
        Instrument stock = adapter.parseSearchItem(objectMapper.readTree(
                "{\"Code\":\"600519\",\"Name\":\"贵州茅台\",\"QuoteID\":\"1.600519\","
                        + "\"SecurityTypeName\":\"沪A\",\"Classify\":\"AStock\"}"));
        assertThat(stock).isNotNull();
        assertThat(stock.symbol()).isEqualTo("sh600519");
        assertThat(stock.type()).isEqualTo("STOCK");

        Instrument index = adapter.parseSearchItem(objectMapper.readTree(
                "{\"Code\":\"399006\",\"Name\":\"创业板指\",\"QuoteID\":\"0.399006\","
                        + "\"SecurityTypeName\":\"指数\",\"Classify\":\"Index\"}"));
        assertThat(index).isNotNull();
        assertThat(index.symbol()).isEqualTo("sz399006");
        assertThat(index.type()).isEqualTo("INDEX");

        Instrument etf = adapter.parseSearchItem(objectMapper.readTree(
                "{\"Code\":\"510300\",\"Name\":\"沪深300ETF华泰柏瑞\",\"QuoteID\":\"1.510300\","
                        + "\"SecurityTypeName\":\"基金\",\"Classify\":\"Fund\"}"));
        assertThat(etf).isNotNull();
        assertThat(etf.symbol()).isEqualTo("sh510300");
        assertThat(etf.type()).isEqualTo("STOCK");
    }

    @Test
    void should_parse_hk_stock_and_reject_warrants() throws Exception {
        Instrument stock = adapter.parseSearchItem(objectMapper.readTree(
                "{\"Code\":\"00700\",\"Name\":\"腾讯控股\",\"QuoteID\":\"116.00700\","
                        + "\"SecurityTypeName\":\"港股\",\"Classify\":\"HK\"}"));
        assertThat(stock).isNotNull();
        assertThat(stock.symbol()).isEqualTo("hk00700");
        assertThat(stock.exchange()).isEqualTo("HK");
        assertThat(stock.type()).isEqualTo("STOCK");

        Instrument warrant = adapter.parseSearchItem(objectMapper.readTree(
                "{\"Code\":\"13005\",\"Name\":\"腾讯法兴七三购A\",\"QuoteID\":\"116.13005\","
                        + "\"SecurityTypeName\":\"港股\",\"Classify\":\"HK\"}"));
        assertThat(warrant).isNull();
    }

    @Test
    void should_reject_neeq_and_non_etf_fund() throws Exception {
        Instrument neeq = adapter.parseSearchItem(objectMapper.readTree(
                "{\"Code\":\"835688\",\"Name\":\"平安环保\",\"QuoteID\":\"0.835688\","
                        + "\"SecurityTypeName\":\"三板\",\"Classify\":\"NEEQ\"}"));
        assertThat(neeq).isNull();

        Instrument fund = adapter.parseSearchItem(objectMapper.readTree(
                "{\"Code\":\"000001\",\"Name\":\"华夏成长\",\"QuoteID\":\"0.000001\","
                        + "\"SecurityTypeName\":\"基金\",\"Classify\":\"Fund\"}"));
        assertThat(fund).isNull();

        Instrument szEtf = adapter.parseSearchItem(objectMapper.readTree(
                "{\"Code\":\"159819\",\"Name\":\"人工智能ETF易方达\",\"QuoteID\":\"0.159819\","
                        + "\"SecurityTypeName\":\"基金\",\"Classify\":\"Fund\"}"));
        assertThat(szEtf).isNotNull();
        assertThat(szEtf.symbol()).isEqualTo("sz159819");
    }
}
