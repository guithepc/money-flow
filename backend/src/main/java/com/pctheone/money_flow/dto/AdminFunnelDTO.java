package com.pctheone.money_flow.dto;

import java.util.List;

//---- Activation funnel for the admin dashboard (PCT-67): one row for every signup week plus the all-time total.
//---- Each stage counts the owners of the cohort that reached it, independently of the other stages: since the PWA
//---- onboarding an owner can finish onboarding and register transactions without ever linking Telegram.
public record AdminFunnelDTO(Cohort total, List<Cohort> weeks) {

    /**
     * @param week                      Monday of the signup week (yyyy-mm-dd); null for the all-time total
     * @param signedUp                  owners created in the cohort
     * @param linkedTelegram            telegram_chat_id set
     * @param finishedOnboarding        onboarding_step = DONE
     * @param firstTransaction          at least one transaction
     * @param returnedNextWeek          registered a transaction between day 7 and day 14 after signup
     * @param returnEligible            owners who signed up at least 14 days ago (base for returnedNextWeek)
     * @param medianHoursToFirstTransaction median of signup -> first transaction, in hours; null without transactions
     */
    public record Cohort(
            String week,
            long signedUp,
            long linkedTelegram,
            long finishedOnboarding,
            long firstTransaction,
            long returnedNextWeek,
            long returnEligible,
            Double medianHoursToFirstTransaction
    ) {}
}
