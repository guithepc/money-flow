package com.pctheone.money_flow.services.ai;

//---- AI is switched off (ai.enabled=false) or today's estimated spend reached ai.daily-budget-usd.
//---- Nothing is sent to OpenAI; the rest of the app keeps working.
public class AiPausedException extends RuntimeException {

    public AiPausedException(String reason) {
        super(reason);
    }
}
