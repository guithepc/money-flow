package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.dto.PortfolioOperationDTO;
import com.pctheone.money_flow.dto.PortfolioOperationRequestDTO;
import com.pctheone.money_flow.dto.PortfolioPositionDTO;
import com.pctheone.money_flow.dto.PortfolioPositionView;
import com.pctheone.money_flow.dto.PortfolioSummaryDTO;
import com.pctheone.money_flow.entities.MarketRateEntity;
import com.pctheone.money_flow.entities.OwnerEntity;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.MovementKindEnum;
import com.pctheone.money_flow.enums.OnboardingStepEnum;
import com.pctheone.money_flow.enums.OperationSourceEnum;
import com.pctheone.money_flow.repositories.MarketRateRepository;
import com.pctheone.money_flow.repositories.OwnerRepository;
import com.pctheone.money_flow.services.PortfolioQueryService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

//---- Bitcoin investments against a real database, with fixed quotes. The first case is the receipt Guilherme
//---- sent on 2026-12-06: R$ 20.000,00 total, R$ 120,00 fee, 0,05397513 BTC at R$ 368.317,77, 23/11/2026 15:48.
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PortfolioService.class, MarketDataService.class, PortfolioServiceTest.FixedClock.class})
class PortfolioServiceTest {

    static final Instant NOW = Instant.parse("2026-12-06T22:00:00Z");
    static final Instant RECEIPT_TIME = Instant.parse("2026-11-23T18:48:00Z");

    @TestConfiguration
    static class FixedClock {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @MockitoBean
    MarketHttp http;

    @Autowired
    PortfolioService portfolio;

    @Autowired
    PortfolioQueryService query;

    @Autowired
    OwnerRepository ownerRepository;

    @Autowired
    MarketRateRepository marketRateRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    Integer owner;

    @BeforeEach
    void setUp() {
        marketRateRepository.save(new MarketRateEntity(MarketDataService.BTC_BRL, new BigDecimal("400000"), NOW.minusSeconds(60), "test"));
        marketRateRepository.save(new MarketRateEntity(MarketDataService.BTC_EUR, new BigDecimal("80000"), NOW.minusSeconds(60), "test"));
        marketRateRepository.save(new MarketRateEntity(MarketDataService.EUR_BRL, new BigDecimal("6.25"), NOW.minusSeconds(3600), "test"));
        owner = createOwner("investor");
    }

    @Test
    void theReceiptBuyIsValuedAtTheCurrentQuote() {
        PortfolioOperationDTO op = portfolio.addOperation(owner, receiptBuy());
        Assertions.assertEquals(new BigDecimal("19880.00"), op.applied());
        Assertions.assertEquals(OperationSourceEnum.RECEIPT, op.source());

        PortfolioPositionDTO p = portfolio.summary(owner).positions().getFirst();
        Assertions.assertEquals("Bitcoin", p.label());
        Assertions.assertEquals(CurrencyEnum.BRL, p.currency());
        Assertions.assertEquals(new BigDecimal("0.05397513"), p.quantity());
        //---- The fee is part of what the coins cost.
        Assertions.assertEquals(new BigDecimal("20000.00"), p.invested());
        Assertions.assertEquals(new BigDecimal("370541.03"), p.averagePrice());
        Assertions.assertEquals(new BigDecimal("21590.05"), p.currentValue());
        Assertions.assertEquals(new BigDecimal("1590.05"), p.profit());
        Assertions.assertEquals(new BigDecimal("7.95"), p.profitPercent());
        Assertions.assertEquals(new BigDecimal("3454.41"), p.currentValueEur());
        Assertions.assertFalse(p.stale());
    }

    @Test
    void eachCurrencyHasItsOwnPositionAndTheTotalsAddUp() {
        portfolio.addOperation(owner, receiptBuy());
        portfolio.addOperation(owner, op(MovementKindEnum.CONTRIBUTION, CurrencyEnum.EUR, "2026-12-01T10:00:00Z", "1500", "5", "0.025", null));
        portfolio.addOperation(owner, op(MovementKindEnum.CONTRIBUTION, CurrencyEnum.BRL, "2026-12-02T10:00:00Z", "1000", "0", "0.0025", null));

        PortfolioSummaryDTO s = portfolio.summary(owner);
        Assertions.assertEquals(2, s.positions().size());
        Assertions.assertEquals(new BigDecimal("0.05647513"), s.positions().getFirst().quantity());
        Assertions.assertEquals("Bitcoin (EUR)", s.positions().get(1).label());
        //---- BRL 0.05647513 x 400,000 = 22,590.05; EUR 0.025 x 80,000 = 2,000 = 12,500 BRL.
        Assertions.assertEquals(new BigDecimal("35090.05"), s.totalBrl());
        Assertions.assertEquals(3, portfolio.operations(owner).size());
        Assertions.assertEquals(Instant.parse("2026-12-02T10:00:00Z"), portfolio.operations(owner).getFirst().executedAt());
    }

    @Test
    void agentViewIsInReaisAndScopedToTheOwner() {
        portfolio.addOperation(owner, op(MovementKindEnum.CONTRIBUTION, CurrencyEnum.EUR, "2026-12-01T10:00:00Z", "1500", "0", "0.025", null));
        List<PortfolioPositionView> views = query.positions(owner);
        Assertions.assertEquals(1, views.size());
        PortfolioPositionView v = views.getFirst();
        Assertions.assertEquals("BTC", v.asset());
        Assertions.assertEquals(new BigDecimal("9375.00"), v.investedBrl());
        Assertions.assertEquals(new BigDecimal("12500.00"), v.currentValueBrl());
        Assertions.assertEquals(new BigDecimal("2000.00"), v.currentValueEur());
        Assertions.assertEquals(new BigDecimal("3125.00"), v.profitBrl());
        Assertions.assertNotNull(v.pricedAt());
        Assertions.assertTrue(query.positions(createOwner("other")).isEmpty());
    }

    @Test
    void aSaleTakesCoinsAtTheAverageCost() {
        portfolio.addOperation(owner, receiptBuy());
        PortfolioOperationDTO sale = portfolio.addOperation(owner,
                op(MovementKindEnum.WITHDRAWAL, CurrencyEnum.BRL, "2026-12-01T10:00:00Z", "9900", "100", "0.02697513", null));
        Assertions.assertEquals(new BigDecimal("10000.00"), sale.applied());
        PortfolioPositionDTO p = portfolio.summary(owner).positions().getFirst();
        Assertions.assertEquals(new BigDecimal("0.02700000"), p.quantity());
        Assertions.assertEquals(new BigDecimal("10004.61"), p.invested());
    }

    @Test
    void aSaleBeforeTheBuyIsRefused() {
        portfolio.addOperation(owner, receiptBuy());
        ResponseStatusException e = Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.addOperation(owner,
                op(MovementKindEnum.WITHDRAWAL, CurrencyEnum.BRL, "2026-11-20T10:00:00Z", "5000", "0", "0.01", null)));
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        Assertions.assertEquals(1, portfolio.operations(owner).size());
    }

    @Test
    void deletingABuyThatALaterSaleNeedsIsRefused() {
        Integer buy = portfolio.addOperation(owner, receiptBuy()).operationId();
        Integer sale = portfolio.addOperation(owner,
                op(MovementKindEnum.WITHDRAWAL, CurrencyEnum.BRL, "2026-12-01T10:00:00Z", "4000", "0", "0.01", null)).operationId();
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.deleteOperation(owner, buy));
        portfolio.deleteOperation(owner, sale);
        portfolio.deleteOperation(owner, buy);
        Assertions.assertTrue(portfolio.summary(owner).positions().isEmpty());
    }

    @Test
    void anotherOwnerCannotDeleteTheOperation() {
        Integer buy = portfolio.addOperation(owner, receiptBuy()).operationId();
        ResponseStatusException e = Assertions.assertThrows(ResponseStatusException.class,
                () -> portfolio.deleteOperation(createOwner("intruder"), buy));
        Assertions.assertEquals(HttpStatus.NOT_FOUND, e.getStatusCode());
    }

    @Test
    void numbersThatDoNotAddUpAreRefused() {
        //---- 0.05397513 x 368,317.77 = 19,880.00, but the applied value here is 18,880.00: a misread digit.
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.addOperation(owner,
                op(MovementKindEnum.CONTRIBUTION, CurrencyEnum.BRL, "2026-11-23T18:48:00Z", "19000", "120", "0.05397513", "368317.77")));
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.addOperation(owner,
                op(MovementKindEnum.CONTRIBUTION, CurrencyEnum.BRL, "2026-11-23T18:48:00Z", "100", "100", "0.001", null)));
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.addOperation(owner,
                op(MovementKindEnum.CONTRIBUTION, CurrencyEnum.USD, "2026-11-23T18:48:00Z", "100", "0", "0.001", null)));
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.addOperation(owner,
                op(MovementKindEnum.CONTRIBUTION, CurrencyEnum.BRL, "2026-12-08T10:00:00Z", "100", "0", "0.001", null)));
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.addOperation(owner,
                op(MovementKindEnum.CONTRIBUTION, CurrencyEnum.BRL, "2026-11-23T18:48:00Z", "100", "0", null, null)));
    }

    @Test
    void oldQuoteIsShownButFlaggedStale() {
        marketRateRepository.save(new MarketRateEntity(MarketDataService.BTC_BRL, new BigDecimal("350000"), NOW.minusSeconds(6 * 3600), "test"));
        portfolio.addOperation(owner, receiptBuy());
        PortfolioPositionDTO p = portfolio.summary(owner).positions().getFirst();
        Assertions.assertEquals(new BigDecimal("18891.30"), p.currentValue());
        Assertions.assertTrue(p.stale());
    }

    @Test
    void withoutAnyQuoteTheValueIsUnknown() {
        marketRateRepository.deleteAll();
        portfolio.addOperation(owner, receiptBuy());
        PortfolioPositionDTO p = portfolio.summary(owner).positions().getFirst();
        Assertions.assertNull(p.currentValue());
        Assertions.assertNull(p.profit());
        Assertions.assertTrue(p.stale());
    }

    @Test
    void deletingTheOwnerTakesTheInvestments() {
        portfolio.addOperation(owner, receiptBuy());
        jdbcTemplate.update("DELETE FROM owner WHERE owner_id = ?", owner);
        Assertions.assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM investment_position WHERE owner_id = ?", Integer.class, owner));
        Assertions.assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM investment_movement WHERE owner_id = ?", Integer.class, owner));
    }

    static PortfolioOperationRequestDTO receiptBuy() {
        return new PortfolioOperationRequestDTO(MovementKindEnum.CONTRIBUTION, CurrencyEnum.BRL, RECEIPT_TIME,
                new BigDecimal("20000.00"), new BigDecimal("120.00"), new BigDecimal("0.05397513"),
                new BigDecimal("368317.77"), OperationSourceEnum.RECEIPT);
    }

    static PortfolioOperationRequestDTO op(MovementKindEnum kind, CurrencyEnum currency, String at, String total, String fee,
                                           String qty, String price) {
        return new PortfolioOperationRequestDTO(kind, currency, Instant.parse(at), new BigDecimal(total), new BigDecimal(fee),
                qty == null ? null : new BigDecimal(qty), price == null ? null : new BigDecimal(price), null);
    }

    //---- Setters instead of the all-args constructor, which changes when columns go away.
    private Integer createOwner(String prefix) {
        OwnerEntity owner = new OwnerEntity();
        owner.setName(prefix);
        owner.setEmail(prefix + "-" + UUID.randomUUID() + "@portfolio.test");
        owner.setPasswordHash("x".repeat(60));
        owner.setOnboardingStep(OnboardingStepEnum.DONE);
        return ownerRepository.save(owner).getOwnerId();
    }
}
