package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.repositories.InvestmentMovementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

//---- Keeps the cached market data fresh: BTC every few minutes, CDI and PTAX on business-day mornings
//---- (the Central Bank publishes yesterday's CDI around 9h Brasília; later runs catch a late publication).
//---- Off in tests (portfolio.market-data.jobs.enabled=false) so nothing reaches the network.
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "portfolio.market-data.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class MarketDataJobs {

    private final MarketDataService marketDataService;
    private final InvestmentMovementRepository movementRepository;

    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "${portfolio.btc-refresh:PT10M}")
    public void refreshBtc() {
        marketDataService.refreshBtc();
    }

    @Scheduled(initialDelayString = "PT40S", fixedDelayString = "PT24H")
    public void onStartup() {
        refreshDaily();
    }

    @Scheduled(cron = "0 30 9,11,15 * * MON-FRI", zone = "America/Sao_Paulo")
    public void refreshDaily() {
        marketDataService.refreshEurBrl();
        movementRepository.oldestCdiMovementDate().ifPresent(marketDataService::ensureCdiSince);
    }
}
