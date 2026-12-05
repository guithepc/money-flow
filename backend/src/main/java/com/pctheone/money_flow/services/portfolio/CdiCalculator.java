package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.enums.MovementKindEnum;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

//---- Value of a CDI-indexed product (CDB, LCI/LCA, caixinha) from its contributions and withdrawals.
//---- Each business day's CDI (SGS series 12, % per day) grows the money by 1 + cdi/100 x pct/100.
//---- A contribution made on day D earns from D's rate on; the value on day T uses every rate dated before T
//---- (today's CDI is only published tomorrow). Withdrawals take money from the oldest contributions first,
//---- which is how banks apply the regressive income tax.
public final class CdiCalculator {

    static final MathContext MC = new MathContext(20, RoundingMode.HALF_EVEN);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private CdiCalculator() {
    }

    public record Flow(MovementKindEnum kind, LocalDate date, BigDecimal amount) {
    }

    //---- gross: what the position is worth before tax; principal: money still invested (after withdrawals);
    //---- incomeTax: estimated regressive IR on the remaining income (zero when tax exempt);
    //---- overdrawn: what withdrawals took beyond what the position held at the time (should be zero).
    public record Result(BigDecimal gross, BigDecimal principal, BigDecimal incomeTax, LocalDate lastRateDate,
                         BigDecimal overdrawn) {
        public BigDecimal net() {
            return gross.subtract(incomeTax);
        }
    }

    private static final class Lot {
        final LocalDate start;
        BigDecimal units;
        BigDecimal principal;

        Lot(LocalDate start, BigDecimal units, BigDecimal principal) {
            this.start = start;
            this.units = units;
            this.principal = principal;
        }
    }

    public static Result value(List<Flow> flows, BigDecimal cdiPercent, boolean taxExempt,
                               Map<LocalDate, BigDecimal> dailyRates, LocalDate valuationDate) {
        NavigableMap<LocalDate, BigDecimal> index = cumulativeIndex(dailyRates, cdiPercent, valuationDate);
        List<Flow> ordered = new ArrayList<>(flows);
        //---- On the same day, contributions go in before withdrawals come out.
        ordered.sort(Comparator.comparing(Flow::date).thenComparing(f -> f.kind() == MovementKindEnum.WITHDRAWAL));

        List<Lot> lots = new ArrayList<>();
        BigDecimal overdrawn = BigDecimal.ZERO;
        for (Flow flow : ordered) {
            if (flow.date().isAfter(valuationDate)) {
                continue;
            }
            BigDecimal idx = indexAt(index, flow.date());
            if (flow.kind() == MovementKindEnum.CONTRIBUTION) {
                lots.add(new Lot(flow.date(), flow.amount().divide(idx, MC), flow.amount()));
            } else {
                overdrawn = overdrawn.add(withdraw(lots, flow.amount(), idx));
            }
        }

        BigDecimal valuationIdx = indexAt(index, valuationDate);
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal principal = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        for (Lot lot : lots) {
            BigDecimal value = lot.units.multiply(valuationIdx, MC);
            gross = gross.add(value);
            principal = principal.add(lot.principal);
            BigDecimal income = value.subtract(lot.principal);
            if (!taxExempt && income.signum() > 0) {
                long days = ChronoUnit.DAYS.between(lot.start, valuationDate);
                tax = tax.add(income.multiply(IncomeTax.regressiveRate(days), MC));
            }
        }
        LocalDate lastRateDate = index.isEmpty() ? null : index.lastKey();
        return new Result(money(gross), money(principal), money(tax), lastRateDate, money(overdrawn));
    }

    //---- Returns what could not be taken because the position did not hold it.
    private static BigDecimal withdraw(List<Lot> lots, BigDecimal amount, BigDecimal idx) {
        BigDecimal remaining = amount;
        while (remaining.signum() > 0 && !lots.isEmpty()) {
            Lot oldest = lots.getFirst();
            BigDecimal value = oldest.units.multiply(idx, MC);
            if (value.compareTo(remaining) <= 0) {
                lots.removeFirst();
                remaining = remaining.subtract(value);
            } else {
                BigDecimal share = remaining.divide(value, MC);
                oldest.units = oldest.units.multiply(BigDecimal.ONE.subtract(share), MC);
                oldest.principal = oldest.principal.multiply(BigDecimal.ONE.subtract(share), MC);
                remaining = BigDecimal.ZERO;
            }
        }
        return remaining;
    }

    //---- index.get(d) = product of the daily factors of every rate dated on or before d.
    private static NavigableMap<LocalDate, BigDecimal> cumulativeIndex(Map<LocalDate, BigDecimal> dailyRates,
                                                                       BigDecimal cdiPercent, LocalDate valuationDate) {
        BigDecimal share = cdiPercent.divide(HUNDRED, MC);
        NavigableMap<LocalDate, BigDecimal> index = new TreeMap<>();
        BigDecimal acc = BigDecimal.ONE;
        for (Map.Entry<LocalDate, BigDecimal> e : new TreeMap<>(dailyRates).entrySet()) {
            if (!e.getKey().isBefore(valuationDate)) {
                break;
            }
            BigDecimal factor = BigDecimal.ONE.add(e.getValue().divide(HUNDRED, MC).multiply(share, MC));
            acc = acc.multiply(factor, MC);
            index.put(e.getKey(), acc);
        }
        return index;
    }

    //---- Growth accumulated by the start of day d: every rate dated strictly before d.
    private static BigDecimal indexAt(NavigableMap<LocalDate, BigDecimal> index, LocalDate d) {
        Map.Entry<LocalDate, BigDecimal> e = index.lowerEntry(d);
        return e == null ? BigDecimal.ONE : e.getValue();
    }

    static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_EVEN);
    }
}
