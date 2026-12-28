package com.triagedeck.invest.provider;

import java.math.BigDecimal;

import org.springframework.stereotype.Component;

import com.triagedeck.invest.config.InvestProperties;
import com.triagedeck.invest.market.Symbols;

/** 从腾讯行情字段读取 PE(TTM)/PB（A 股、指数可用；ETF/缺失时返回 null）。 */
@Component
public class TencentValuationAdapter extends HttpQuoteSupport implements ValuationProvider {

    public TencentValuationAdapter(InvestProperties properties) {
        super(properties.getQuote().getRequestTimeout());
    }

    @Override
    public String name() {
        return "tencent";
    }

    @Override
    public Valuation fetch(String symbol) {
        String normalized = Symbols.normalize(symbol);
        if (normalized.startsWith("hk")) {
            return new Valuation(null, null, null, name());
        }
        try {
            byte[] bytes = getBytes("https://qt.gtimg.cn/q=" + normalized, "https://gu.qq.com");
            String body = decodeGbk(bytes);
            int first = body.indexOf('"');
            int last = body.lastIndexOf('"');
            if (first < 0 || last <= first) {
                return new Valuation(null, null, null, name());
            }
            String[] p = body.substring(first + 1, last).split("~", -1);
            BigDecimal pe = p.length > 39 ? positive(parseDecimal(p[39])) : null;
            BigDecimal pb = p.length > 46 ? positive(parseDecimal(p[46])) : null;
            return new Valuation(pe, pb, null, name());
        } catch (Exception exception) {
            return new Valuation(null, null, null, name());
        }
    }

    private static BigDecimal positive(BigDecimal value) {
        return value != null && value.signum() > 0 ? value : null;
    }
}
