package com.pctheone.money_flow.services.agent.tools;

import com.pctheone.money_flow.dto.CaptureResponseDTO;
import com.pctheone.money_flow.dto.TransactionRegistrationResultDTO;
import com.pctheone.money_flow.services.TransactionCaptureService;
import com.pctheone.money_flow.services.TransactionCaptureService.CategoryNotFound;
import com.pctheone.money_flow.services.TransactionCaptureService.CategoryTypeMismatch;
import com.pctheone.money_flow.services.TransactionCaptureService.NoAccount;
import com.pctheone.money_flow.services.TransactionCaptureService.AmountRefused;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.services.ai.SpokenAmounts;
import com.pctheone.money_flow.services.TransactionCaptureService.NotUnderstood;
import com.pctheone.money_flow.services.TransactionCaptureService.Outcome;
import com.pctheone.money_flow.services.TransactionCaptureService.Registered;
import com.pctheone.money_flow.services.agent.AgentContext;
import com.pctheone.money_flow.services.agent.AgentTool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.pctheone.money_flow.services.agent.ToolSchemas.*;

//---- "Gastei 25 no mercado": goes through the same parser and checks as /api/capture, so categories, accounts and
//---- amounts are validated in one place. Registered right away, like the capture screen today: the PWA shows it
//---- with Undo and Edit.
@Component
public class RegisterTransactionTool implements AgentTool {

    @Autowired
    TransactionCaptureService transactionCaptureService;

    //---- Guardrails P0: above these an amount is only registered after the owner confirms it in a new message.
    @Value("${agent.large-amount.brl:50000}")
    BigDecimal largeAmountBrl = new BigDecimal("50000");

    @Value("${agent.large-amount.eur:10000}")
    BigDecimal largeAmountEur = new BigDecimal("10000");

    @Value("${agent.large-amount.usd:10000}")
    BigDecimal largeAmountUsd = new BigDecimal("10000");

    @Override
    public String name() {
        return "register_transaction";
    }

    @Override
    public String description() {
        return "Registers ONE expense or income the owner said they made, e.g. 'gastei 25 no mercado no Nubank'. Call it "
                + "once per transaction. Pass the owner's own words for that single transaction, with the amount, the "
                + "item and the account if they said one. Never call it for a question. Set confirmed_large_amount to true only "
                + "when a previous call answered NEEDS_CONFIRMATION and the owner then said yes.";
    }

    @Override
    public boolean writes() {
        return true;
    }

    @Override
    public Map<String, Object> parameters() {
        return object(Map.of(
                "sentence", string("The owner's words for this one transaction, in their language"),
                "confirmed_large_amount", bool("true only after NEEDS_CONFIRMATION and the owner's yes; otherwise false")));
    }

    @Override
    public Object execute(JsonNode arguments, AgentContext context) {
        String sentence = text(arguments, "sentence").orElseThrow(() -> new IllegalArgumentException("sentence is required"));
        if (sentence.length() > 300)
            throw new IllegalArgumentException("sentence is too long");
        boolean confirmed = arguments != null && arguments.path("confirmed_large_amount").asBoolean(false);
        Outcome outcome;
        try {
            outcome = transactionCaptureService.capture(sentence, context.ownerId(), guard(context, confirmed));
        } catch (IOException e) {
            return Map.of("status", "UNAVAILABLE");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        switch (outcome) {
            case Registered registered -> {
                TransactionRegistrationResultDTO r = registered.result();
                context.registered().add(new CaptureResponseDTO.Transaction(r.getTransactionId(), registered.operationType(),
                        r.getAmount(), r.getCurrency(), r.getAccountDescription(), r.getCategoryDescription(), r.getNewBalance(), r.getDescription()));
                result.put("status", "REGISTERED");
                result.put("type", registered.operationType().name());
                result.put("amount", r.getAmount());
                result.put("currency", r.getCurrency().name());
                result.put("category", r.getCategoryDescription());
                result.put("account", r.getAccountDescription());
                result.put("new_account_balance", r.getNewBalance());
            }
            case CategoryNotFound notFound -> {
                result.put("status", "CATEGORY_NOT_FOUND");
                result.put("suggested_category", notFound.suggestedName());
                result.put("category_type", notFound.type().name());
            }
            case CategoryTypeMismatch mismatch -> {
                result.put("status", "CATEGORY_TYPE_MISMATCH");
                result.put("category", mismatch.category());
                result.put("category_type", mismatch.categoryType().name());
            }
            case NoAccount ignored -> result.put("status", "NO_ACCOUNT");
            case AmountRefused refused -> {
                result.put("status", refused.reason());
                result.put("amount", refused.amount());
                if (refused.currency() != null)
                    result.put("currency", refused.currency().name());
            }
            case NotUnderstood ignored -> result.put("status", "NOT_UNDERSTOOD");
        }
        return result;
    }

    //---- Two checks before anything is saved:
    //----  AMOUNT_NOT_SAID: the amount is not among the numbers the owner said this turn or in their previous message.
    //----    The agent rewrites the sentence and a second model extracts the amount, so either could change it; text
    //----    planted in a transaction description could too. Nothing is registered that the owner did not say.
    //----  NEEDS_CONFIRMATION: a large amount (a misheard "mil") waits for the owner's yes in a new message.
    TransactionCaptureService.AmountGuard guard(AgentContext context, boolean confirmed) {
        return (amount, currency) -> {
            if (!SpokenAmounts.said(amount, context.ownerWords()))
                return Optional.of("AMOUNT_NOT_SAID");
            if (!confirmed && amount.compareTo(largeAmount(currency)) > 0)
                return Optional.of("NEEDS_CONFIRMATION");
            return Optional.empty();
        };
    }

    private BigDecimal largeAmount(CurrencyEnum currency) {
        if (currency == null)
            return largeAmountEur.min(largeAmountUsd).min(largeAmountBrl);
        return switch (currency) {
            case BRL -> largeAmountBrl;
            case EUR -> largeAmountEur;
            case USD -> largeAmountUsd;
        };
    }
}
