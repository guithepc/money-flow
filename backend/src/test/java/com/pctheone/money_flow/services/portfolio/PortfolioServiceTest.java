package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.dto.PortfolioMovementRequestDTO;
import com.pctheone.money_flow.dto.PortfolioPositionDTO;
import com.pctheone.money_flow.dto.PortfolioPositionRequestDTO;
import com.pctheone.money_flow.dto.PortfolioPositionView;
import com.pctheone.money_flow.dto.PortfolioSummaryDTO;
import com.pctheone.money_flow.entities.CdiDailyRateEntity;
import com.pctheone.money_flow.entities.MarketRateEntity;
import com.pctheone.money_flow.entities.OwnerEntity;
import com.pctheone.money_flow.enums.AssetTypeEnum;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.MovementKindEnum;
import com.pctheone.money_flow.enums.OnboardingStepEnum;
import com.pctheone.money_flow.repositories.CdiDailyRateRepository;
import com.pctheone.money_flow.repositories.InvestmentPositionRepository;
import com.pctheone.money_flow.repositories.MarketRateRepository;
import com.pctheone.money_flow.repositories.OwnerRepository;
import com.pctheone.money_flow.services.PortfolioQueryService;
import com.pctheone.money_flow.utils.Json;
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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

//---- Portfolio against a real database, valued on 01/11/2025 with October 2025's CDI and fixed quotes.
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PortfolioService.class, MarketDataService.class, PortfolioServiceTest.FixedClock.class})
class PortfolioServiceTest {

    static final Instant NOW = Instant.parse("2025-11-01T12:00:00Z");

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
    CdiDailyRateRepository cdiRepository;

    @Autowired
    MarketRateRepository marketRateRepository;

    @Autowired
    InvestmentPositionRepository positionRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    Integer owner;

    @BeforeEach
    void setUp() throws Exception {
        when(http.getJson(anyString(), anyMap())).thenReturn(Json.MAPPER.readTree("[]"));
        cdiRepository.deleteAll();
        CdiCalculatorTest.OCTOBER_2025.forEach((date, rate) -> cdiRepository.save(new CdiDailyRateEntity(date, rate)));
        marketRateRepository.save(new MarketRateEntity(MarketDataService.BTC_BRL, new BigDecimal("500000"), NOW.minusSeconds(60), "test"));
        marketRateRepository.save(new MarketRateEntity(MarketDataService.BTC_EUR, new BigDecimal("80000"), NOW.minusSeconds(60), "test"));
        marketRateRepository.save(new MarketRateEntity(MarketDataService.EUR_BRL, new BigDecimal("6.25"), NOW.minusSeconds(3600), "test"));
        owner = createOwner("investor");
    }

    @Test
    void cdbAtHundredTenPercentIsValuedWithTheStoredCdi() {
        Integer cdb = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.CDI, "CDB Inter", null, new BigDecimal("110"), false)).positionId();
        portfolio.addMovement(owner, cdb, contribution("2025-10-01", "1000", null));

        PortfolioPositionDTO p = portfolio.summary(owner).positions().getFirst();
        Assertions.assertEquals(new BigDecimal("1000.00"), p.invested());
        Assertions.assertEquals(new BigDecimal("1014.04"), p.currentValue());
        Assertions.assertEquals(new BigDecimal("14.04"), p.profit());
        Assertions.assertEquals(new BigDecimal("1.40"), p.profitPercent());
        Assertions.assertEquals(new BigDecimal("3.16"), p.incomeTax());
        Assertions.assertEquals(new BigDecimal("1010.88"), p.netValue());
        Assertions.assertEquals(new BigDecimal("162.25"), p.currentValueEur());
        Assertions.assertFalse(p.stale());
    }

    @Test
    void bitcoinBoughtInEurosIsValuedAtTheEuroQuote() {
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, CurrencyEnum.EUR, null, null)).positionId();
        portfolio.addMovement(owner, btc, contribution("2025-06-01", "1500", "0.025"));

        PortfolioPositionDTO p = portfolio.summary(owner).positions().getFirst();
        Assertions.assertEquals("Bitcoin", p.label());
        Assertions.assertEquals(new BigDecimal("0.02500000"), p.quantity());
        Assertions.assertEquals(new BigDecimal("2000.00"), p.currentValue());
        Assertions.assertEquals(new BigDecimal("500.00"), p.profit());
        Assertions.assertEquals(new BigDecimal("33.33"), p.profitPercent());
        Assertions.assertEquals(new BigDecimal("12500.00"), p.currentValueBrl());
        Assertions.assertFalse(p.stale());
    }

    @Test
    void summaryAddsUpPositionsInBothCurrencies() {
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, "Carteira fria", CurrencyEnum.BRL, null, null)).positionId();
        portfolio.addMovement(owner, btc, contribution("2025-06-01", "4000", "0.01"));
        Integer lci = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.CDI, "LCI", null, new BigDecimal("100"), true)).positionId();
        portfolio.addMovement(owner, lci, contribution("2025-10-01", "1000", null));

        PortfolioSummaryDTO s = portfolio.summary(owner);
        //---- 0.01 x 500,000 = 5,000 BRL plus the LCI's 1,012.76.
        Assertions.assertEquals(new BigDecimal("6012.76"), s.totalBrl());
        Assertions.assertEquals(new BigDecimal("6.25"), s.eurBrl());
        Assertions.assertEquals(new BigDecimal("0.00"), s.positions().get(1).incomeTax());
    }

    @Test
    void agentViewIsInReaisAndScopedToTheOwner() {
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, CurrencyEnum.EUR, null, null)).positionId();
        portfolio.addMovement(owner, btc, contribution("2025-06-01", "1500", "0.025"));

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
    void anotherOwnerCannotTouchThePosition() {
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, null, null, null)).positionId();
        Integer intruder = createOwner("intruder");
        ResponseStatusException e = Assertions.assertThrows(ResponseStatusException.class,
                () -> portfolio.addMovement(intruder, btc, contribution("2025-06-01", "100", "0.001")));
        Assertions.assertEquals(HttpStatus.NOT_FOUND, e.getStatusCode());
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.deletePosition(intruder, btc));
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.movementsOf(intruder, btc));
    }

    @Test
    void cannotSellMoreBitcoinThanHeld() {
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, null, null, null)).positionId();
        portfolio.addMovement(owner, btc, contribution("2025-06-01", "1000", "0.002"));
        ResponseStatusException e = Assertions.assertThrows(ResponseStatusException.class,
                () -> portfolio.addMovement(owner, btc, new PortfolioMovementRequestDTO(MovementKindEnum.WITHDRAWAL, LocalDate.parse("2025-07-01"), new BigDecimal("2000"), new BigDecimal("0.003"))));
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
    }

    @Test
    void aSaleDatedBeforeTheBuyIsRefused() {
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, null, null, null)).positionId();
        portfolio.addMovement(owner, btc, contribution("2025-10-10", "5000", "1"));
        ResponseStatusException e = Assertions.assertThrows(ResponseStatusException.class,
                () -> portfolio.addMovement(owner, btc, withdrawal("2025-10-01", "2500", "0.5")));
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        Assertions.assertEquals(new BigDecimal("1.00000000"), portfolio.summary(owner).positions().getFirst().quantity());
    }

    @Test
    void deletingABuyThatLaterSalesNeedIsRefused() {
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, null, null, null)).positionId();
        Integer buy = portfolio.addMovement(owner, btc, contribution("2025-10-01", "5000", "1")).movementId();
        portfolio.addMovement(owner, btc, withdrawal("2025-10-10", "2500", "0.5"));
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.deleteMovement(owner, buy));
        Assertions.assertEquals(2, portfolio.movementsOf(owner, btc).size());
    }

    @Test
    void cdiWithdrawalBeyondTheBalanceIsRefusedButRoundingIsTolerated() {
        Integer cdb = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.CDI, "CDB", null, new BigDecimal("100"), false)).positionId();
        Integer in = portfolio.addMovement(owner, cdb, contribution("2025-10-01", "1000", null)).movementId();
        //---- Worth 1,012.76 on 01/11: R$ 0.50 over is rounding against the bank, R$ 50 over is a mistake.
        Assertions.assertThrows(ResponseStatusException.class,
                () -> portfolio.addMovement(owner, cdb, withdrawal("2025-11-01", "1062.76", null)));
        Integer out = portfolio.addMovement(owner, cdb, withdrawal("2025-11-01", "1013.26", null)).movementId();
        Assertions.assertEquals(new BigDecimal("0.00"), portfolio.summary(owner).positions().getFirst().currentValue());
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.deleteMovement(owner, in));
        portfolio.deleteMovement(owner, out);
        portfolio.deleteMovement(owner, in);
    }

    @Test
    void invalidInputIsRejected() {
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.createPosition(owner,
                new PortfolioPositionRequestDTO(AssetTypeEnum.CDI, "CDB", null, null, false)));
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.createPosition(owner,
                new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, "BTC", CurrencyEnum.USD, null, null)));
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, null, null, null)).positionId();
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.addMovement(owner, btc, contribution("2025-06-01", "1000", null)));
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.addMovement(owner, btc, contribution("2025-12-01", "1000", "0.01")));
        Assertions.assertThrows(ResponseStatusException.class, () -> portfolio.addMovement(owner, btc, contribution("2025-06-01", "-5", "0.01")));
    }

    @Test
    void oldQuoteIsShownButFlaggedStale() {
        marketRateRepository.save(new MarketRateEntity(MarketDataService.BTC_BRL, new BigDecimal("450000"), NOW.minusSeconds(6 * 3600), "test"));
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, null, null, null)).positionId();
        portfolio.addMovement(owner, btc, contribution("2025-06-01", "4000", "0.01"));
        PortfolioPositionDTO p = portfolio.summary(owner).positions().getFirst();
        Assertions.assertEquals(new BigDecimal("4500.00"), p.currentValue());
        Assertions.assertTrue(p.stale());
    }

    @Test
    void withoutAnyQuoteTheValueIsUnknown() {
        marketRateRepository.deleteAll();
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, null, null, null)).positionId();
        portfolio.addMovement(owner, btc, contribution("2025-06-01", "4000", "0.01"));
        PortfolioPositionDTO p = portfolio.summary(owner).positions().getFirst();
        Assertions.assertNull(p.currentValue());
        Assertions.assertNull(p.profit());
        Assertions.assertTrue(p.stale());
    }

    @Test
    void deletingAPositionTakesItsMovements() {
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, null, null, null)).positionId();
        Integer movement = portfolio.addMovement(owner, btc, contribution("2025-06-01", "4000", "0.01")).movementId();
        portfolio.deleteMovement(owner, movement);
        Assertions.assertTrue(portfolio.movementsOf(owner, btc).isEmpty());
        portfolio.deletePosition(owner, btc);
        Assertions.assertTrue(portfolio.summary(owner).positions().isEmpty());
    }

    @Test
    void deletingTheOwnerTakesThePortfolio() {
        Integer btc = portfolio.createPosition(owner, new PortfolioPositionRequestDTO(AssetTypeEnum.BTC, null, null, null, null)).positionId();
        portfolio.addMovement(owner, btc, contribution("2025-06-01", "4000", "0.01"));
        jdbcTemplate.update("DELETE FROM owner WHERE owner_id = ?", owner);
        Assertions.assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM investment_position WHERE owner_id = ?", Integer.class, owner));
        Assertions.assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM investment_movement WHERE owner_id = ?", Integer.class, owner));
    }

    private static PortfolioMovementRequestDTO contribution(String date, String amount, String qty) {
        return new PortfolioMovementRequestDTO(MovementKindEnum.CONTRIBUTION, LocalDate.parse(date), new BigDecimal(amount),
                qty == null ? null : new BigDecimal(qty));
    }

    private static PortfolioMovementRequestDTO withdrawal(String date, String amount, String qty) {
        return new PortfolioMovementRequestDTO(MovementKindEnum.WITHDRAWAL, LocalDate.parse(date), new BigDecimal(amount),
                qty == null ? null : new BigDecimal(qty));
    }

    //---- Setters instead of the all-args constructor, which changes when the Telegram columns go away.
    private Integer createOwner(String prefix) {
        OwnerEntity owner = new OwnerEntity();
        owner.setName(prefix);
        owner.setEmail(prefix + "-" + UUID.randomUUID() + "@portfolio.test");
        owner.setPasswordHash("x".repeat(60));
        owner.setOnboardingStep(OnboardingStepEnum.DONE);
        return ownerRepository.save(owner).getOwnerId();
    }
}
