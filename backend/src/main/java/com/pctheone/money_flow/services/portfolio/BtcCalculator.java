package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.enums.MovementKindEnum;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

//---- Bitcoin holding by average cost: buys add coins and cost; a sale takes coins out at the average cost,
//---- so the cost left is what the remaining coins cost. Amounts are in the position's currency, fees included.
public final class BtcCalculator {

    private BtcCalculator() {
    }

    public record Flow(MovementKindEnum kind, LocalDate date, BigDecimal amount, BigDecimal quantity) {
    }

    public record Result(BigDecimal quantity, BigDecimal cost) {
    }

    //---- The first sale, in date order, of more coins than the position held on that day; empty when consistent.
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
        List<Flow> ordered = ordered(flows);
        BigDecimal quantity = BigDecimal.ZERO;
        BigDecimal cost = BigDecimal.ZERO;
        for (Flow flow : ordered) {
            if (flow.kind() == MovementKindEnum.CONTRIBUTION) {
                quantity = quantity.add(flow.quantity());
                cost = cost.add(flow.amount());
            } else if (quantity.signum() > 0) {
                BigDecimal sold = flow.quantity().min(quantity);
                BigDecimal share = sold.divide(quantity, CdiCalculator.MC);
                cost = cost.subtract(cost.multiply(share, CdiCalculator.MC));
                quantity = quantity.subtract(sold);
            }
        }
        return new Result(quantity.setScale(8, RoundingMode.HALF_EVEN), CdiCalculator.money(cost));
    }

    //---- On the same day, buys go in before sales come out.
    private static List<Flow> ordered(List<Flow> flows) {
        List<Flow> ordered = new ArrayList<>(flows);
        ordered.sort(Comparator.comparing(Flow::date).thenComparing(f -> f.kind() == MovementKindEnum.WITHDRAWAL));
        return ordered;
    }
}
