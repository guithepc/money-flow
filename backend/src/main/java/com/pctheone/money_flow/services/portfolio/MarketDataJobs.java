package com.pctheone.money_flow.services.portfolio;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

//---- Keeps the cached market data fresh: BTC every few minutes, PTAX on business-day afternoons
//---- (the Central Bank closes the day's PTAX around 13h Brasília).
//---- Off in tests (portfolio.market-data.jobs.enabled=false) so nothing reaches the network.
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "portfolio.market-data.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class MarketDataJobs {

    private final MarketDataService marketDataService;

    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "${portfolio.btc-refresh:PT10M}")
    public void refreshBtc() {
        marketDataService.refreshBtc();
    }

    @Scheduled(initialDelayString = "PT40S", fixedDelayString = "PT24H")
    public void onStartup() {
        marketDataService.refreshEurBrl();
    }

    @Scheduled(cron = "0 30 13,16 * * MON-FRI", zone = "America/Sao_Paulo")
    public void refreshDaily() {
        marketDataService.refreshEurBrl();
    }
}
