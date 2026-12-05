package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.entities.CdiDailyRateEntity;
import com.pctheone.money_flow.entities.MarketRateEntity;
import com.pctheone.money_flow.repositories.CdiDailyRateRepository;
import com.pctheone.money_flow.repositories.MarketRateRepository;
import com.pctheone.money_flow.utils.Json;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//---- Market data with the network replaced: fallbacks, last value kept, CDI backfill.
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PortfolioService.class, MarketDataService.class, PortfolioServiceTest.FixedClock.class})
class MarketDataServiceTest {

    @MockitoBean
    MarketHttp http;

    @Autowired
    MarketDataService marketData;

    @Autowired
    MarketRateRepository marketRateRepository;

    @Autowired
    CdiDailyRateRepository cdiRepository;

    @BeforeEach
    void clean() {
        marketRateRepository.deleteAll();
        cdiRepository.deleteAll();
    }

    @Test
    void binanceQuoteIsStored() throws Exception {
        when(http.getJson(contains("symbol=BTCEUR"), anyMap())).thenReturn(Json.MAPPER.readTree("{\"symbol\":\"BTCEUR\",\"price\":\"81234.56000000\"}"));
        when(http.getJson(contains("symbol=BTCBRL"), anyMap())).thenReturn(Json.MAPPER.readTree("{\"symbol\":\"BTCBRL\",\"price\":\"512345.00000000\"}"));

        Assertions.assertTrue(marketData.refreshBtc());
        MarketRateEntity eur = marketData.rate(MarketDataService.BTC_EUR).orElseThrow();
        Assertions.assertEquals(0, new BigDecimal("81234.56").compareTo(eur.getValue()));
        Assertions.assertEquals("binance", eur.getSource());
        Assertions.assertEquals(PortfolioServiceTest.NOW, eur.getPricedAt());
        verify(http, never()).getJson(contains("coingecko"), anyMap());
    }

    @Test
    void coinGeckoIsTheFallback() throws Exception {
        when(http.getJson(contains("binance"), anyMap())).thenThrow(new IOException("HTTP 451"));
        when(http.getJson(contains("coingecko"), anyMap())).thenReturn(Json.MAPPER.readTree("{\"bitcoin\":{\"eur\":80000,\"brl\":500000.5}}"));

        Assertions.assertTrue(marketData.refreshBtc());
        Assertions.assertEquals("coingecko", marketData.rate(MarketDataService.BTC_BRL).orElseThrow().getSource());
        Assertions.assertEquals(0, new BigDecimal("500000.5").compareTo(marketData.rate(MarketDataService.BTC_BRL).orElseThrow().getValue()));
    }

    @Test
    void whenEverySourceFailsTheLastQuoteStays() throws Exception {
        marketRateRepository.save(new MarketRateEntity(MarketDataService.BTC_BRL, new BigDecimal("400000"), PortfolioServiceTest.NOW.minusSeconds(86400), "binance"));
        when(http.getJson(contains("binance"), anyMap())).thenThrow(new IOException("down"));
        when(http.getJson(contains("coingecko"), anyMap())).thenThrow(new IOException("down"));

        Assertions.assertFalse(marketData.refreshBtc());
        Assertions.assertEquals(0, new BigDecimal("400000").compareTo(marketData.rate(MarketDataService.BTC_BRL).orElseThrow().getValue()));
    }

    @Test
    void ptaxEuroIsStored() throws Exception {
        when(http.getJson(contains("sgs.21619"), anyMap())).thenReturn(Json.MAPPER.readTree("[{\"data\":\"31/10/2025\",\"valor\":\"6.2360\"}]"));
        Assertions.assertTrue(marketData.refreshEurBrl());
        Assertions.assertEquals(0, new BigDecimal("6.236").compareTo(marketData.rate(MarketDataService.EUR_BRL).orElseThrow().getValue()));
    }

    @Test
    void cdiIsFetchedFromTheFirstNeededDayAndOnlyTheGapAfterwards() throws Exception {
        when(http.getJson(startsWith("https://api.bcb.gov.br/dados/serie/bcdata.sgs.12/dados?formato=json&dataInicial=01/10/2025&dataFinal=01/11/2025"), anyMap()))
                .thenReturn(Json.MAPPER.readTree("[{\"data\":\"30/10/2025\",\"valor\":\"0.055131\"},{\"data\":\"31/10/2025\",\"valor\":\"0.055131\"}]"));
        marketData.ensureCdiSince(LocalDate.of(2025, 10, 1));
        Assertions.assertEquals(2, cdiRepository.count());

        //---- A contribution dated earlier: only the days before the oldest stored are asked for.
        when(http.getJson(contains("dataInicial=01/09/2025&dataFinal=29/10/2025"), anyMap()))
                .thenReturn(Json.MAPPER.readTree("[{\"data\":\"01/09/2025\",\"valor\":\"0.055131\"}]"));
        when(http.getJson(contains("dataInicial=01/11/2025&dataFinal=01/11/2025"), anyMap()))
                .thenReturn(Json.MAPPER.readTree("[]"));
        marketData.ensureCdiSince(LocalDate.of(2025, 9, 1));
        Assertions.assertEquals(3, cdiRepository.count());
        Map<LocalDate, BigDecimal> rates = marketData.cdiRates(LocalDate.of(2025, 9, 1), LocalDate.of(2025, 11, 1));
        Assertions.assertEquals(3, rates.size());
    }

    @Test
    void cdiFailureKeepsWhatIsStored() throws Exception {
        cdiRepository.save(new CdiDailyRateEntity(LocalDate.of(2025, 10, 31), new BigDecimal("0.055131")));
        when(http.getJson(contains("sgs.12"), anyMap())).thenThrow(new IOException("timeout"));
        marketData.ensureCdiSince(LocalDate.of(2025, 10, 1));
        Assertions.assertEquals(1, cdiRepository.count());
    }
}
