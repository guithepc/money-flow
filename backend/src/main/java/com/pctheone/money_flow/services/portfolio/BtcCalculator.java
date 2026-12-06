package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.enums.MovementKindEnum;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

//---- Bitcoin holding by average cost: buys add coins and cost; a sale takes coins out at the average cost,
//---- so the cost left is what the remaining coins cost. Amounts are in the position's currency, fees included.
public final class BtcCalculator {

    static final MathContext MC = new MathContext(20, RoundingMode.HALF_EVEN);

    private BtcCalculator() {
    }

    public record Flow(MovementKindEnum kind, Instant at, BigDecimal amount, BigDecimal quantity) {
    }

    public record Result(BigDecimal quantity, BigDecimal cost) {
    }

    //---- The first sale, in time order, of more coins than the position held at that moment; empty when consistent.
    //---- holding() would quietly cap such a sale, so writes check this first.
    public static Optional<Flow> firstOversell(List<Flow> flows) {
        BigDecimal quantity = BigDecimal.ZERO;
        for (Flow flow : ordered(flows)) {
            if (flow.kind() == MovementKindEnum.CONTRIBUTION) {
                quantity = quantity.add(flow.quantity());
            } else if (flow.quantity().compareTo(quantity) > 0) {
                return Optional.of(flow);
            } else {
                quantity = quantity.subtract(flow.quantity());
            }
        }
        return Optional.empty();
    }

    public static Result holding(List<Flow> flows) {
        BigDecimal quantity = BigDecimal.ZERO;
        BigDecimal cost = BigDecimal.ZERO;
        for (Flow flow : ordered(flows)) {
            if (flow.kind() == MovementKindEnum.CONTRIBUTION) {
                quantity = quantity.add(flow.quantity());
                cost = cost.add(flow.amount());
            } else if (quantity.signum() > 0) {
                BigDecimal sold = flow.quantity().min(quantity);
                BigDecimal share = sold.divide(quantity, MC);
                cost = cost.subtract(cost.multiply(share, MC));
                quantity = quantity.subtract(sold);
            }
        }
        return new Result(quantity.setScale(8, RoundingMode.HALF_EVEN), money(cost));
    }

    static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_EVEN);
    }

    //---- At the same instant, buys go in before sales come out.
    private static List<Flow> ordered(List<Flow> flows) {
        List<Flow> ordered = new ArrayList<>(flows);
        ordered.sort(Comparator.comparing(Flow::at).thenComparing(f -> f.kind() == MovementKindEnum.WITHDRAWAL));
        return ordered;
    }
}
