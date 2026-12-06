package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.dto.PortfolioOperationDTO;
import com.pctheone.money_flow.dto.PortfolioOperationRequestDTO;
import com.pctheone.money_flow.dto.PortfolioPositionDTO;
import com.pctheone.money_flow.dto.PortfolioPositionView;
import com.pctheone.money_flow.dto.PortfolioSummaryDTO;
import com.pctheone.money_flow.entities.InvestmentMovementEntity;
import com.pctheone.money_flow.entities.InvestmentPositionEntity;
import com.pctheone.money_flow.entities.MarketRateEntity;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.MovementKindEnum;
import com.pctheone.money_flow.enums.OperationSourceEnum;
import com.pctheone.money_flow.repositories.InvestmentMovementRepository;
import com.pctheone.money_flow.repositories.InvestmentPositionRepository;
import com.pctheone.money_flow.services.PortfolioQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

//---- Bitcoin investments (PCT-117): each buy or sale as the exchange receipt shows it, and the holding valued now.
//---- One position per owner and currency (BRL or EUR), created with its first operation.
//---- Every read and write is scoped by the owner from the token. Valuing never calls the network: it uses the
//---- quotes MarketDataService keeps in the database, and says when they are stale.
@Service
@RequiredArgsConstructor
public class PortfolioService implements PortfolioQueryService {

    static final ZoneId BRAZIL = ZoneId.of("America/Sao_Paulo");
    //---- Times the agent shows: Lisbon for now, until there is a per-user zone.
    static final ZoneId DISPLAY_ZONE = ZoneId.of("Europe/Lisbon");
    private static final Duration BTC_STALE_AFTER = Duration.ofMinutes(30);
    //---- applied vs quantity x price on a receipt: beyond 2% one of the numbers was typed or read wrong.
    private static final BigDecimal PRICE_TOLERANCE = new BigDecimal("0.02");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final InvestmentPositionRepository positionRepository;
    private final InvestmentMovementRepository movementRepository;
    private final MarketDataService marketData;
    private final Clock clock;

    // ------------------------------------------------------------------ writes

    @Transactional
    public PortfolioOperationDTO addOperation(Integer ownerId, PortfolioOperationRequestDTO request) {
        if (request.kind() == null) {
            throw badRequest("kind is required (CONTRIBUTION for a buy, WITHDRAWAL for a sale)");
        }
        CurrencyEnum currency = request.currency() == null ? CurrencyEnum.BRL : request.currency();
        if (currency == CurrencyEnum.USD) {
            throw badRequest("Bitcoin operations are in BRL or EUR");
        }
        Instant now = clock.instant();
        Instant executedAt = request.executedAt() == null ? now : request.executedAt();
        if (executedAt.isAfter(now.plus(Duration.ofMinutes(5)))) {
            throw badRequest("the operation cannot be in the future");
        }
        if (request.total() == null || request.total().signum() <= 0) {
            throw badRequest("total must be positive");
        }
        if (request.btcQuantity() == null || request.btcQuantity().signum() <= 0) {
            throw badRequest("btcQuantity must be positive");
        }
        BigDecimal fee = request.fee() == null ? BigDecimal.ZERO : request.fee();
        if (fee.signum() < 0 || (request.kind() == MovementKindEnum.CONTRIBUTION && fee.compareTo(request.total()) >= 0)) {
            throw badRequest("fee must be zero or more, and less than the total of a buy");
        }
        if (request.price() != null && request.price().signum() <= 0) {
            throw badRequest("price must be positive");
        }
        BigDecimal total = request.total().setScale(2, RoundingMode.HALF_EVEN);
        fee = fee.setScale(2, RoundingMode.HALF_EVEN);
        BigDecimal quantity = request.btcQuantity().setScale(8, RoundingMode.HALF_EVEN);
        BigDecimal applied = applied(request.kind(), total, fee);
        if (request.price() != null) {
            BigDecimal expected = quantity.multiply(request.price());
            BigDecimal gap = applied.subtract(expected).abs();
            if (gap.compareTo(expected.multiply(PRICE_TOLERANCE)) > 0) {
                throw badRequest("quantity x price (" + BtcCalculator.money(expected).toPlainString()
                        + ") does not match the applied value (" + applied.toPlainString() + "): check the numbers");
            }
        }

        InvestmentPositionEntity position = positionRepository.findByOwnerIdAndCurrency(ownerId, currency)
                .orElseGet(() -> newPosition(ownerId, currency));
        InvestmentMovementEntity movement = new InvestmentMovementEntity();
        movement.setPositionId(position.getPositionId());
        movement.setOwnerId(ownerId);
        movement.setKind(request.kind());
        movement.setExecutedAt(executedAt);
        movement.setMovementDate(LocalDateTime.ofInstant(executedAt, BRAZIL).toLocalDate());
        movement.setAmount(total);
        movement.setFee(fee);
        movement.setBtcQuantity(quantity);
        movement.setPrice(request.price());
        movement.setSource(request.source() == null ? OperationSourceEnum.MANUAL : request.source());

        List<InvestmentMovementEntity> after = new ArrayList<>(movements(ownerId, position.getPositionId()));
        after.add(movement);
        checkNoOversell(after);
        movementRepository.save(movement);
        return toDto(movement, currency);
    }

    @Transactional
    public void deleteOperation(Integer ownerId, Integer operationId) {
        InvestmentMovementEntity movement = movementRepository.findByMovementIdAndOwnerId(operationId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "operation not found"));
        List<InvestmentMovementEntity> after = new ArrayList<>(movements(ownerId, movement.getPositionId()));
        after.removeIf(m -> m.getMovementId().equals(operationId));
        checkNoOversell(after);
        movementRepository.delete(movement);
    }

    //---- Operations are valued in time order, so every sale must fit in what was held at that moment: a sale
    //---- dated before the buys, or deleting a buy that later sales depend on, is refused instead of being
    //---- quietly dropped from the value.
    private static void checkNoOversell(List<InvestmentMovementEntity> movements) {
        BtcCalculator.firstOversell(flows(movements)).ifPresent(sale -> {
            throw badRequest("the sale of " + sale.quantity().toPlainString() + " BTC is more than was held at that moment");
        });
    }

    private InvestmentPositionEntity newPosition(Integer ownerId, CurrencyEnum currency) {
        InvestmentPositionEntity position = new InvestmentPositionEntity();
        position.setOwnerId(ownerId);
        position.setCurrency(currency);
        position.setLabel(currency == CurrencyEnum.BRL ? "Bitcoin" : "Bitcoin (EUR)");
        return positionRepository.save(position);
    }

    // ------------------------------------------------------------------ reads

    //---- Newest first, for the history list.
    public List<PortfolioOperationDTO> operations(Integer ownerId) {
        Map<Integer, CurrencyEnum> currencies = new HashMap<>();
        positionRepository.findByOwnerIdOrderByPositionIdAsc(ownerId).forEach(p -> currencies.put(p.getPositionId(), p.getCurrency()));
        return movementRepository.findByOwnerIdOrderByExecutedAtAscMovementIdAsc(ownerId).stream()
                .sorted(Comparator.comparing(InvestmentMovementEntity::getExecutedAt).reversed())
                .map(m -> toDto(m, currencies.get(m.getPositionId())))
                .toList();
    }

    public PortfolioSummaryDTO summary(Integer ownerId) {
        Rates rates = rates();
        List<InvestmentMovementEntity> all = movementRepository.findByOwnerIdOrderByExecutedAtAscMovementIdAsc(ownerId);
        List<PortfolioPositionDTO> positions = new ArrayList<>();
        BigDecimal totalBrl = BigDecimal.ZERO;
        BigDecimal totalEur = BigDecimal.ZERO;
        for (InvestmentPositionEntity position : positionRepository.findByOwnerIdOrderByPositionIdAsc(ownerId)) {
            List<InvestmentMovementEntity> own = all.stream().filter(m -> m.getPositionId().equals(position.getPositionId())).toList();
            if (own.isEmpty()) {
                continue;
            }
            PortfolioPositionDTO dto = value(position, own, rates);
            positions.add(dto);
            totalBrl = dto.currentValueBrl() == null ? totalBrl : totalBrl.add(dto.currentValueBrl());
            totalEur = dto.currentValueEur() == null ? totalEur : totalEur.add(dto.currentValueEur());
        }
        return new PortfolioSummaryDTO(positions, totalBrl, totalEur,
                rates.eurBrl.map(MarketRateEntity::getValue).orElse(null),
                rates.eurBrl.map(MarketRateEntity::getPricedAt).orElse(null));
    }

    //---- Contract with the voice agent (PCT-116): values in BRL (and EUR).
    @Override
    public List<PortfolioPositionView> positions(Integer ownerId) {
        Rates rates = rates();
        return summary(ownerId).positions().stream().map(p -> new PortfolioPositionView(
                "BTC",
                p.label(),
                p.quantity(),
                toBrl(p.invested(), p.currency(), rates),
                p.currentValueBrl(),
                p.currentValueEur(),
                toBrl(p.profit(), p.currency(), rates),
                p.profitPercent(),
                p.pricedAt() == null ? null : LocalDateTime.ofInstant(p.pricedAt(), DISPLAY_ZONE)
        )).toList();
    }

    // ------------------------------------------------------------------ valuation

    private record Rates(Optional<MarketRateEntity> btcEur, Optional<MarketRateEntity> btcBrl, Optional<MarketRateEntity> eurBrl) {
    }

    private Rates rates() {
        return new Rates(marketData.rate(MarketDataService.BTC_EUR), marketData.rate(MarketDataService.BTC_BRL),
                marketData.rate(MarketDataService.EUR_BRL));
    }

    private PortfolioPositionDTO value(InvestmentPositionEntity position, List<InvestmentMovementEntity> movements, Rates rates) {
        BtcCalculator.Result holding = BtcCalculator.holding(flows(movements));
        Optional<MarketRateEntity> quote = position.getCurrency() == CurrencyEnum.EUR ? rates.btcEur : rates.btcBrl;
        BigDecimal current = quote.map(q -> BtcCalculator.money(holding.quantity().multiply(q.getValue()))).orElse(null);
        Instant pricedAt = quote.map(MarketRateEntity::getPricedAt).orElse(null);
        boolean stale = pricedAt == null || pricedAt.isBefore(clock.instant().minus(BTC_STALE_AFTER));
        BigDecimal invested = holding.cost();
        BigDecimal profit = current == null ? null : current.subtract(invested);
        BigDecimal profitPercent = profit == null || invested.signum() == 0 ? null
                : profit.multiply(HUNDRED).divide(invested, 2, RoundingMode.HALF_EVEN);
        BigDecimal averagePrice = holding.quantity().signum() == 0 ? null
                : invested.divide(holding.quantity(), 2, RoundingMode.HALF_EVEN);
        return new PortfolioPositionDTO(position.getPositionId(), position.getLabel(), position.getCurrency(),
                holding.quantity(), invested, averagePrice, current, profit, profitPercent,
                toBrl(current, position.getCurrency(), rates), toEur(current, position.getCurrency(), rates),
                quote.map(MarketRateEntity::getValue).orElse(null), pricedAt, stale);
    }

    private static BigDecimal toBrl(BigDecimal amount, CurrencyEnum currency, Rates rates) {
        if (amount == null) {
            return null;
        }
        if (currency == CurrencyEnum.BRL) {
            return amount;
        }
        return rates.eurBrl.map(r -> BtcCalculator.money(amount.multiply(r.getValue()))).orElse(null);
    }

    private static BigDecimal toEur(BigDecimal amount, CurrencyEnum currency, Rates rates) {
        if (amount == null) {
            return null;
        }
        if (currency == CurrencyEnum.EUR) {
            return amount;
        }
        return rates.eurBrl.map(r -> amount.divide(r.getValue(), 2, RoundingMode.HALF_EVEN)).orElse(null);
    }

    // ------------------------------------------------------------------ helpers

    private List<InvestmentMovementEntity> movements(Integer ownerId, Integer positionId) {
        return movementRepository.findByPositionIdAndOwnerIdOrderByExecutedAtAscMovementIdAsc(positionId, ownerId);
    }

    private static List<BtcCalculator.Flow> flows(List<InvestmentMovementEntity> movements) {
        return movements.stream()
                .map(m -> new BtcCalculator.Flow(m.getKind(), m.getExecutedAt(), m.getAmount(), m.getBtcQuantity()))
                .toList();
    }

    //---- A buy's fee comes out of the money paid; a sale's fee was taken before the money arrived.
    static BigDecimal applied(MovementKindEnum kind, BigDecimal total, BigDecimal fee) {
        return kind == MovementKindEnum.CONTRIBUTION ? total.subtract(fee) : total.add(fee);
    }

    private static PortfolioOperationDTO toDto(InvestmentMovementEntity m, CurrencyEnum currency) {
        return new PortfolioOperationDTO(m.getMovementId(), m.getKind(), currency, m.getExecutedAt(), m.getAmount(),
                m.getFee(), applied(m.getKind(), m.getAmount(), m.getFee()), m.getBtcQuantity(), m.getPrice(), m.getSource());
    }

    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
