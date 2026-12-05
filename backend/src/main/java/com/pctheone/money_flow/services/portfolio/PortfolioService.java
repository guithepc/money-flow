package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.dto.PortfolioMovementDTO;
import com.pctheone.money_flow.dto.PortfolioMovementRequestDTO;
import com.pctheone.money_flow.dto.PortfolioPositionDTO;
import com.pctheone.money_flow.dto.PortfolioPositionRequestDTO;
import com.pctheone.money_flow.dto.PortfolioPositionView;
import com.pctheone.money_flow.dto.PortfolioSummaryDTO;
import com.pctheone.money_flow.entities.InvestmentMovementEntity;
import com.pctheone.money_flow.entities.InvestmentPositionEntity;
import com.pctheone.money_flow.entities.MarketRateEntity;
import com.pctheone.money_flow.enums.AssetTypeEnum;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.MovementKindEnum;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

//---- Investment portfolio (PCT-117): positions, their movements, and their value now.
//---- Every read and write is scoped by the owner from the token. Valuing never calls the network: it uses
//---- the market data MarketDataService keeps in the database, and says when that data is stale.
@Service
@RequiredArgsConstructor
public class PortfolioService implements PortfolioQueryService {

    //---- CDI dates are business days in Brazil; the agent and UI show times in the owner's zone (Lisbon for now).
    static final ZoneId BRAZIL = ZoneId.of("America/Sao_Paulo");
    static final ZoneId DISPLAY_ZONE = ZoneId.of("Europe/Lisbon");
    private static final Duration BTC_STALE_AFTER = Duration.ofMinutes(30);
    //---- A long weekend plus a late publication: older than this, the CDI feed is not being updated.
    private static final int CDI_STALE_AFTER_DAYS = 5;
    private static final int MAX_LABEL = 80;
    private static final BigDecimal CDI_WITHDRAWAL_SLACK = BigDecimal.ONE;

    private final InvestmentPositionRepository positionRepository;
    private final InvestmentMovementRepository movementRepository;
    private final MarketDataService marketData;
    private final Clock clock;

    // ------------------------------------------------------------------ writes

    @Transactional
    public PortfolioPositionDTO createPosition(Integer ownerId, PortfolioPositionRequestDTO request) {
        if (request.assetType() == null) {
            throw badRequest("assetType is required (BTC or CDI)");
        }
        String label = request.label() == null || request.label().isBlank()
                ? defaultLabel(request) : request.label().trim();
        if (label.length() > MAX_LABEL) {
            throw badRequest("label is too long");
        }
        InvestmentPositionEntity position = new InvestmentPositionEntity();
        position.setOwnerId(ownerId);
        position.setAssetType(request.assetType());
        position.setLabel(label);
        if (request.assetType() == AssetTypeEnum.CDI) {
            if (request.cdiPercent() == null || request.cdiPercent().signum() <= 0 || request.cdiPercent().compareTo(BigDecimal.valueOf(1000)) > 0) {
                throw badRequest("cdiPercent is required for CDI (e.g. 100 or 110)");
            }
            if (request.currency() != null && request.currency() != CurrencyEnum.BRL) {
                throw badRequest("CDI positions are in BRL");
            }
            position.setCurrency(CurrencyEnum.BRL);
            position.setCdiPercent(request.cdiPercent());
            position.setTaxExempt(Boolean.TRUE.equals(request.taxExempt()));
        } else {
            CurrencyEnum currency = request.currency() == null ? CurrencyEnum.BRL : request.currency();
            if (currency == CurrencyEnum.USD) {
                throw badRequest("BTC positions are in EUR or BRL");
            }
            position.setCurrency(currency);
        }
        positionRepository.save(position);
        return value(position, List.of(), rates());
    }

    @Transactional
    public void deletePosition(Integer ownerId, Integer positionId) {
        positionRepository.delete(position(ownerId, positionId));
    }

    public PortfolioMovementDTO addMovement(Integer ownerId, Integer positionId, PortfolioMovementRequestDTO request) {
        InvestmentPositionEntity position = position(ownerId, positionId);
        LocalDate today = LocalDate.now(clock.withZone(BRAZIL));
        LocalDate date = request.date() == null ? today : request.date();
        if (request.kind() == null) {
            throw badRequest("kind is required (CONTRIBUTION or WITHDRAWAL)");
        }
        if (date.isAfter(today)) {
            throw badRequest("date cannot be in the future");
        }
        if (request.amount() == null || request.amount().signum() <= 0) {
            throw badRequest("amount must be positive");
        }
        BigDecimal quantity = null;
        if (position.getAssetType() == AssetTypeEnum.BTC) {
            if (request.btcQuantity() == null || request.btcQuantity().signum() <= 0) {
                throw badRequest("btcQuantity is required for BTC");
            }
            quantity = request.btcQuantity().setScale(8, RoundingMode.HALF_EVEN);
        } else {
            //---- Before validating, so a withdrawal is checked against the position with its CDI up to date.
            //---- No transaction is open here: a slow Central Bank call holds no connection.
            marketData.ensureCdiSince(date);
        }
        InvestmentMovementEntity movement = new InvestmentMovementEntity();
        movement.setPositionId(positionId);
        movement.setOwnerId(ownerId);
        movement.setKind(request.kind());
        movement.setMovementDate(date);
        movement.setAmount(request.amount().setScale(2, RoundingMode.HALF_EVEN));
        movement.setBtcQuantity(quantity);
        List<InvestmentMovementEntity> after = new ArrayList<>(movements(ownerId, positionId));
        after.add(movement);
        checkConsistent(position, after);
        movementRepository.save(movement);
        return toDto(movement);
    }

    @Transactional
    public void deleteMovement(Integer ownerId, Integer movementId) {
        InvestmentMovementEntity movement = movementRepository.findByMovementIdAndOwnerId(movementId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "movement not found"));
        InvestmentPositionEntity position = position(ownerId, movement.getPositionId());
        List<InvestmentMovementEntity> after = new ArrayList<>(movements(ownerId, movement.getPositionId()));
        after.removeIf(m -> m.getMovementId().equals(movementId));
        checkConsistent(position, after);
        movementRepository.delete(movement);
    }

    //---- Movements are valued in date order, so every withdrawal must fit in what the position held on its own
    //---- date: a sale dated before the buy, or deleting a buy that later sales depend on, is refused rather than
    //---- quietly dropped from the value. CDI gets R$ 1 of slack for rounding against the bank's statement.
    private void checkConsistent(InvestmentPositionEntity position, List<InvestmentMovementEntity> movements) {
        if (position.getAssetType() == AssetTypeEnum.BTC) {
            BtcCalculator.firstOversell(btcFlows(movements)).ifPresent(sale -> {
                throw badRequest("the sale of " + sale.quantity().toPlainString() + " BTC on " + sale.date()
                        + " is more than the position held on that day");
            });
            return;
        }
        LocalDate today = LocalDate.now(clock.withZone(BRAZIL));
        List<CdiCalculator.Flow> flows = movements.stream()
                .map(m -> new CdiCalculator.Flow(m.getKind(), m.getMovementDate(), m.getAmount())).toList();
        LocalDate since = flows.stream().map(CdiCalculator.Flow::date).min(LocalDate::compareTo).orElse(today);
        CdiCalculator.Result result = CdiCalculator.value(flows, position.getCdiPercent(), position.isTaxExempt(),
                marketData.cdiRates(since, today), today);
        if (result.overdrawn().compareTo(CDI_WITHDRAWAL_SLACK) > 0) {
            throw badRequest("withdrawals are more than the position held, by " + result.overdrawn().toPlainString());
        }
    }

    // ------------------------------------------------------------------ reads

    public List<PortfolioMovementDTO> movementsOf(Integer ownerId, Integer positionId) {
        position(ownerId, positionId);
        return movements(ownerId, positionId).stream().map(PortfolioService::toDto).toList();
    }

    public PortfolioSummaryDTO summary(Integer ownerId) {
        Rates rates = rates();
        List<InvestmentMovementEntity> all = movementRepository.findByOwnerIdOrderByMovementDateAscMovementIdAsc(ownerId);
        List<PortfolioPositionDTO> positions = new ArrayList<>();
        BigDecimal totalBrl = BigDecimal.ZERO;
        BigDecimal totalEur = BigDecimal.ZERO;
        for (InvestmentPositionEntity position : positionRepository.findByOwnerIdOrderByPositionIdAsc(ownerId)) {
            List<InvestmentMovementEntity> own = all.stream().filter(m -> m.getPositionId().equals(position.getPositionId())).toList();
            PortfolioPositionDTO dto = value(position, own, rates);
            positions.add(dto);
            totalBrl = dto.currentValueBrl() == null ? totalBrl : totalBrl.add(dto.currentValueBrl());
            totalEur = dto.currentValueEur() == null ? totalEur : totalEur.add(dto.currentValueEur());
        }
        return new PortfolioSummaryDTO(positions, totalBrl, totalEur,
                rates.eurBrl.map(MarketRateEntity::getValue).orElse(null),
                rates.eurBrl.map(MarketRateEntity::getPricedAt).orElse(null));
    }

    //---- Contract with the voice agent (PCT-116): values in BRL (and EUR), gross of tax.
    @Override
    public List<PortfolioPositionView> positions(Integer ownerId) {
        Rates rates = rates();
        return summary(ownerId).positions().stream().map(p -> new PortfolioPositionView(
                p.assetType().name(),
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
        BigDecimal quantity = null;
        BigDecimal invested;
        BigDecimal current;
        BigDecimal incomeTax = BigDecimal.ZERO.setScale(2);
        Instant pricedAt;
        boolean stale;
        if (position.getAssetType() == AssetTypeEnum.BTC) {
            BtcCalculator.Result holding = BtcCalculator.holding(btcFlows(movements));
            quantity = holding.quantity();
            invested = holding.cost();
            Optional<MarketRateEntity> quote = position.getCurrency() == CurrencyEnum.EUR ? rates.btcEur : rates.btcBrl;
            current = quote.map(q -> CdiCalculator.money(holding.quantity().multiply(q.getValue()))).orElse(null);
            pricedAt = quote.map(MarketRateEntity::getPricedAt).orElse(null);
            stale = pricedAt == null || pricedAt.isBefore(clock.instant().minus(BTC_STALE_AFTER));
        } else {
            LocalDate today = LocalDate.now(clock.withZone(BRAZIL));
            List<CdiCalculator.Flow> flows = movements.stream()
                    .map(m -> new CdiCalculator.Flow(m.getKind(), m.getMovementDate(), m.getAmount())).toList();
            LocalDate since = flows.stream().map(CdiCalculator.Flow::date).min(LocalDate::compareTo).orElse(today);
            CdiCalculator.Result result = CdiCalculator.value(flows, position.getCdiPercent(), position.isTaxExempt(),
                    marketData.cdiRates(since, today), today);
            invested = result.principal();
            current = result.gross();
            incomeTax = result.incomeTax();
            LocalDate lastRate = result.lastRateDate();
            pricedAt = lastRate == null ? null : lastRate.atStartOfDay(BRAZIL).toInstant();
            //---- A position with money in it but no CDI for its days: the feed is behind.
            stale = !flows.isEmpty() && (lastRate == null || lastRate.isBefore(today.minusDays(CDI_STALE_AFTER_DAYS)));
        }
        BigDecimal profit = current == null ? null : current.subtract(invested);
        BigDecimal profitPercent = profit == null || invested.signum() == 0 ? null
                : profit.multiply(BigDecimal.valueOf(100)).divide(invested, 2, RoundingMode.HALF_EVEN);
        BigDecimal net = current == null ? null : current.subtract(incomeTax);
        return new PortfolioPositionDTO(position.getPositionId(), position.getAssetType(), position.getLabel(),
                position.getCurrency(), position.getCdiPercent(), position.isTaxExempt(), quantity,
                invested, current, profit, profitPercent, incomeTax, net,
                toBrl(current, position.getCurrency(), rates), toEur(current, position.getCurrency(), rates),
                pricedAt, stale);
    }

    private static BigDecimal toBrl(BigDecimal amount, CurrencyEnum currency, Rates rates) {
        if (amount == null) {
            return null;
        }
        if (currency == CurrencyEnum.BRL) {
            return amount;
        }
        return rates.eurBrl.map(r -> CdiCalculator.money(amount.multiply(r.getValue()))).orElse(null);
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

    private InvestmentPositionEntity position(Integer ownerId, Integer positionId) {
        return positionRepository.findByPositionIdAndOwnerId(positionId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "position not found"));
    }

    private List<InvestmentMovementEntity> movements(Integer ownerId, Integer positionId) {
        return movementRepository.findByPositionIdAndOwnerIdOrderByMovementDateAscMovementIdAsc(positionId, ownerId);
    }

    private static List<BtcCalculator.Flow> btcFlows(List<InvestmentMovementEntity> movements) {
        return movements.stream()
                .map(m -> new BtcCalculator.Flow(m.getKind(), m.getMovementDate(), m.getAmount(), m.getBtcQuantity()))
                .toList();
    }

    private static PortfolioMovementDTO toDto(InvestmentMovementEntity m) {
        return new PortfolioMovementDTO(m.getMovementId(), m.getPositionId(), m.getKind(), m.getMovementDate(),
                m.getAmount(), m.getBtcQuantity());
    }

    private static String defaultLabel(PortfolioPositionRequestDTO request) {
        if (request.assetType() == AssetTypeEnum.BTC) {
            return "Bitcoin";
        }
        return "CDI " + (request.cdiPercent() == null ? "" : request.cdiPercent().stripTrailingZeros().toPlainString() + "%");
    }

    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
