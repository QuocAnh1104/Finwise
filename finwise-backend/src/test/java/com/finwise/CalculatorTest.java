package com.finwise;

import com.finwise.common.Money;
import com.finwise.security.Totp;
import com.finwise.service.debt.Amortization;
import com.finwise.service.debt.StrategySimulator;
import com.finwise.service.debt.StrategySimulator.DebtInput;
import com.finwise.service.debt.StrategySimulator.Mode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kiểm thử đơn vị bắt buộc (BACKEND_MODULES_AND_APIS §8): AmortizationCalculator, StrategySimulator. */
class CalculatorTest {

    @Test
    void amortizationMatchesContractExample() {
        // API_CONTRACT DEBT-07: 12.000.000 đ, 12%/năm, trả 1.400.000 đ → kỳ 1: lãi 120.000, gốc 1.280.000, dư 10.720.000
        Amortization.Result r = Amortization.schedule(12_000_000, 12.0, 1_400_000, LocalDate.of(2026, 12, 10));
        Amortization.Row first = r.rows().get(0);
        assertEquals(120_000, first.interest());
        assertEquals(1_280_000, first.principal());
        assertEquals(10_720_000, first.balance());
        assertEquals(0, r.rows().get(r.rows().size() - 1).balance());
        assertEquals(r.totalPayment(), 12_000_000 + r.totalInterest());
    }

    @Test
    void amortizationAgainstReferenceSpreadsheetFormula() {
        // Bảng tính chuẩn: mỗi kỳ lãi = round(dư nợ × r/12), tổng gốc = dư nợ ban đầu (sai số ≤ 1 đồng)
        Random rnd = new Random(42);
        for (int i = 0; i < 20; i++) {
            long balance = 1_000_000L * (5 + rnd.nextInt(200));
            double rate = 1 + rnd.nextInt(30);
            long pay = Amortization.monthlyInterest(balance, rate) + 200_000 + rnd.nextInt(3_000_000);
            Amortization.Result r = Amortization.schedule(balance, rate, pay, null);
            long b = balance;
            long interest = 0;
            for (Amortization.Row row : r.rows()) {
                long expected = Math.round(b * rate / 1200.0);
                assertTrue(Math.abs(expected - row.interest()) <= 1);
                interest += row.interest();
                b -= row.principal();
            }
            assertEquals(0, b);
            assertEquals(interest, r.totalInterest());
        }
    }

    @Test
    void paymentTooLowIsRejected() {
        assertThrows(Amortization.PaymentTooLow.class, () -> Amortization.schedule(12_000_000, 12.0, 120_000, null));
    }

    @Test
    void avalancheNeverCostsMoreThanSnowballAndBothBeatBaseline() {
        Random rnd = new Random(7);
        for (int k = 0; k < 10; k++) {
            List<DebtInput> debts = List.of(
                    new DebtInput("a", "A", 1_000_000L * (5 + rnd.nextInt(40)), 5 + rnd.nextInt(25), 0),
                    new DebtInput("b", "B", 1_000_000L * (5 + rnd.nextInt(40)), 5 + rnd.nextInt(25), 0),
                    new DebtInput("c", "C", 1_000_000L * (5 + rnd.nextInt(40)), 5 + rnd.nextInt(25), 0));
            List<DebtInput> withMin = debts.stream()
                    .map(d -> new DebtInput(d.id(), d.name(), d.balance(), d.rate(), Math.max(d.balance() / 20, Amortization.minimumPayment(d.balance(), d.rate()) + 100_000)))
                    .toList();
            long base = StrategySimulator.simulate(withMin, 0, Mode.BASELINE).totalInterest();
            long snow = StrategySimulator.simulate(withMin, 1_000_000, Mode.SNOWBALL).totalInterest();
            long aval = StrategySimulator.simulate(withMin, 1_000_000, Mode.AVALANCHE).totalInterest();
            assertTrue(aval <= snow, "avalanche " + aval + " > snowball " + snow);
            assertTrue(snow <= base && aval <= base);
        }
    }

    @Test
    void sharesSumToExactlyHundred() {
        List<Double> s = Money.shares(List.of(3_200_000L, 1_500_000L, 1_500_000L, 900_000L, 1_400_000L));
        assertEquals(100.0, s.stream().mapToDouble(Double::doubleValue).sum(), 1e-9);
        assertEquals("25.000.000 đ", Money.vnd(25_000_000));
        assertEquals("-150.000 đ", Money.vnd(-150_000));
    }

    @Test
    void totpRfc6238Vector() {
        // RFC 6238 phụ lục B: khóa ASCII "12345678901234567890", T = 59 giây → 94287082 (8 chữ số) → 287082 (6 chữ số)
        String secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
        assertTrue(Totp.verify(secret, "287082", 59));
    }
}
