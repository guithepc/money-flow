package com.pctheone.money_flow.services.agent.tools;

import com.pctheone.money_flow.dto.AccountDTO;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.services.AccountService;

import java.util.List;

//---- Amounts in different currencies are never summed (there is no exchange rate): every total is per currency.
final class OwnerCurrencies {

    private OwnerCurrencies() {}

    static List<CurrencyEnum> of(AccountService accountService, Integer ownerId) {
        return accountService.listAllAccounts(ownerId).stream()
                .map(AccountDTO::getCurrency)
                .distinct()
                .sorted()
                .toList();
    }
}
