package com.pctheone.money_flow.config;

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.pctheone.money_flow.services.ai.AiUsageService;
import com.pctheone.money_flow.services.ai.GuardedOpenAIClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import java.time.Duration;

@Configuration
public class OpenAIConfig {

    //---- Single shared client. Lazy so the app still boots without OPENAI_API_KEY (only AI features need it).
    //---- Wrapped by GuardedOpenAIClient: budget, store(false), safety identifier, per-feature timeout, usage audit.
    //---- The client-wide timeout is the ceiling (the slowest feature, statements); one retry at most, so a failing
    //---- call costs at most two attempts.
    @Bean(destroyMethod = "close")
    @Lazy
    public OpenAIClient openAIClient(AiUsageService aiUsageService) {
        OpenAIClient raw = OpenAIOkHttpClient.builder()
                .fromEnv()
                .timeout(Duration.ofSeconds(180))
                .maxRetries(1)
                .build();
        return GuardedOpenAIClient.wrap(raw, aiUsageService);
    }
}
