package com.finwise.service;

import com.finwise.config.AppProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Quy đổi số tiền từ Plaid về số nguyên VND (API_CONTRACT §14 điểm 3: Backend chịu trách nhiệm quy đổi).
 * Plaid sandbox trả USD → nhân tỷ giá cố định {@code app.plaid.usd-to-vnd-rate}.
 */
@Component
public class CurrencyConverter {

    private final long usdRate;

    public CurrencyConverter(AppProperties props) {
        this.usdRate = props.getPlaid().getUsdToVndRate();
    }

    public long toVnd(double amount, String currency) {
        String c = currency == null ? "USD" : currency.toUpperCase(Locale.ROOT);
        double v = switch (c) {
            case "VND" -> amount;
            case "EUR" -> amount * usdRate * 1.08;
            default -> amount * usdRate;
        };
        return Math.round(v);
    }

    public Long toVndOrNull(Double amount, String currency) {
        return amount == null ? null : toVnd(amount, currency);
    }
}
