package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.entities.CdiDailyRateEntity;
import com.pctheone.money_flow.entities.MarketRateEntity;
import com.pctheone.money_flow.repositories.CdiDailyRateRepository;
import com.pctheone.money_flow.repositories.MarketRateRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

//---- Market data for the portfolio, cached in the database so a down API never blanks the screen:
//---- - BTC in EUR and BRL: Binance public ticker (no key), CoinGecko as fallback;
//---- - EUR/BRL: Central Bank PTAX (SGS series 21619, euro sell rate);
//---- - daily CDI: Central Bank SGS series 12 (% per business day).
//---- No method here is transactional on purpose: each repository save commits on its own, so a slow API call
//---- never holds a pooled connection while it downloads.
@Slf4j
@Service
public class MarketDataService {

    public static final String BTC_EUR = "BTC_EUR";
    public static final String BTC_BRL = "BTC_BRL";
    public static final String EUR_BRL = "EUR_BRL";

    private static final String SGS = "https://api.bcb.gov.br/dados/serie/bcdata.sgs.%d/dados";
    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    //---- SGS refuses daily-series windows over 10 years; ask in 5-year slices.
    private static final int CDI_WINDOW_YEARS = 5;

    private final MarketHttp http;
    private final MarketRateRepository marketRateRepository;
    private final CdiDailyRateRepository cdiDailyRateRepository;
    private final Clock clock;
    private final String coinGeckoKey;

    public MarketDataService(MarketHttp http, MarketRateRepository marketRateRepository,
                             CdiDailyRateRepository cdiDailyRateRepository, Clock clock,
                             @Value("${portfolio.coingecko-api-key:}") String coinGeckoKey) {
        this.http = http;
        this.marketRateRepository = marketRateRepository;
        this.cdiDailyRateRepository = cdiDailyRateRepository;
        this.clock = clock;
        this.coinGeckoKey = coinGeckoKey;
    }

    public Optional<MarketRateEntity> rate(String key) {
        return marketRateRepository.findById(key);
    }

    //---- True when the BTC quote was refreshed; false keeps the last stored one.
    public boolean refreshBtc() {
        Instant now = clock.instant();
        try {
            BigDecimal eur = binance("BTCEUR");
            BigDecimal brl = binance("BTCBRL");
            save(BTC_EUR, eur, now, "binance");
            save(BTC_BRL, brl, now, "binance");
            return true;
        } catch (Exception e) {
            log.warn("Binance BTC quote failed ({}), trying CoinGecko", e.getMessage());
        }
        try {
            Map<String, String> headers = coinGeckoKey.isBlank() ? Map.of() : Map.of("x-cg-demo-api-key", coinGeckoKey);
            JsonNode node = http.getJson("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=eur,brl", headers)
                    .path("bitcoin");
            save(BTC_EUR, positive(node.path("eur").asString()), now, "coingecko");
            save(BTC_BRL, positive(node.path("brl").asString()), now, "coingecko");
            return true;
        } catch (Exception e) {
            log.warn("CoinGecko BTC quote failed ({}); keeping the last stored quote", e.getMessage());
            return false;
        }
    }

    public boolean refreshEurBrl() {
        try {
            JsonNode last = http.getJson(SGS.formatted(21619) + "/ultimos/1?formato=json", Map.of()).path(0);
            LocalDate date = LocalDate.parse(last.path("data").asString(), BR_DATE);
            save(EUR_BRL, positive(last.path("valor").asString()), date.atTime(13, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant(), "bcb-ptax");
            return true;
        } catch (Exception e) {
            log.warn("PTAX EUR/BRL failed ({}); keeping the last stored rate", e.getMessage());
            return false;
        }
    }

    //---- Makes sure every published CDI from `from` up to today is stored: fills the gap before the oldest
    //---- stored day (a contribution dated in the past) and after the newest (new business days).
    public void ensureCdiSince(LocalDate from) {
        LocalDate today = LocalDate.now(clock);
        Optional<LocalDate> oldest = cdiDailyRateRepository.findTopByOrderByRateDateAsc().map(CdiDailyRateEntity::getRateDate);
        Optional<LocalDate> newest = cdiDailyRateRepository.findTopByOrderByRateDateDesc().map(CdiDailyRateEntity::getRateDate);
        try {
            if (oldest.isEmpty()) {
                fetchCdi(from, today);
                return;
            }
            if (from.isBefore(oldest.get())) {
                fetchCdi(from, oldest.get().minusDays(1));
            }
            if (newest.get().isBefore(today)) {
                fetchCdi(newest.get().plusDays(1), today);
            }
        } catch (Exception e) {
            log.warn("CDI from the Central Bank failed ({}); values use the CDI stored so far", e.getMessage());
        }
    }

    public Map<LocalDate, BigDecimal> cdiRates(LocalDate from, LocalDate toExclusive) {
        Map<LocalDate, BigDecimal> rates = new TreeMap<>();
        cdiDailyRateRepository.findByRateDateGreaterThanEqualAndRateDateLessThanOrderByRateDateAsc(from, toExclusive)
                .forEach(r -> rates.put(r.getRateDate(), r.getRatePercent()));
        return rates;
    }

    private void fetchCdi(LocalDate from, LocalDate to) throws Exception {
        LocalDate start = from;
        while (!start.isAfter(to)) {
            LocalDate end = start.plusYears(CDI_WINDOW_YEARS).minusDays(1);
            if (end.isAfter(to)) {
                end = to;
            }
            String url = SGS.formatted(12) + "?formato=json&dataInicial=" + start.format(BR_DATE) + "&dataFinal=" + end.format(BR_DATE);
            List<CdiDailyRateEntity> rows = new ArrayList<>();
            for (JsonNode row : http.getJson(url, Map.of())) {
                rows.add(new CdiDailyRateEntity(LocalDate.parse(row.path("data").asString(), BR_DATE),
                        new BigDecimal(row.path("valor").asString())));
            }
            cdiDailyRateRepository.saveAll(rows);
            log.info("Stored {} CDI days from {} to {}", rows.size(), start, end);
            start = end.plusDays(1);
        }
    }

    private BigDecimal binance(String symbol) throws Exception {
        JsonNode node = http.getJson("https://api.binance.com/api/v3/ticker/price?symbol=" + symbol, Map.of());
        return positive(node.path("price").asString());
    }

    private static BigDecimal positive(String raw) {
        BigDecimal value = new BigDecimal(raw);
        if (value.signum() <= 0) {
            throw new IllegalStateException("non-positive quote " + raw);
        }
        return value;
    }

    private void save(String key, BigDecimal value, Instant pricedAt, String source) {
        marketRateRepository.save(new MarketRateEntity(key, value, pricedAt, source));
    }
}
