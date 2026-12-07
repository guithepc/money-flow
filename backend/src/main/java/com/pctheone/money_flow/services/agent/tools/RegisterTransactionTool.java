package com.pctheone.money_flow.services.agent.tools;

import com.pctheone.money_flow.dto.CaptureResponseDTO;
import com.pctheone.money_flow.dto.TransactionRegistrationResultDTO;
import com.pctheone.money_flow.services.TransactionCaptureService;
import com.pctheone.money_flow.services.TransactionCaptureService.CategoryNotFound;
import com.pctheone.money_flow.services.TransactionCaptureService.CategoryTypeMismatch;
import com.pctheone.money_flow.services.TransactionCaptureService.NoAccount;
import com.pctheone.money_flow.services.TransactionCaptureService.NotUnderstood;
import com.pctheone.money_flow.services.TransactionCaptureService.Outcome;
import com.pctheone.money_flow.services.TransactionCaptureService.Registered;
import com.pctheone.money_flow.services.agent.AgentContext;
import com.pctheone.money_flow.services.agent.AgentTool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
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

    @Override
    public String name() {
        return "register_transaction";
    }

    @Override
    public String description() {
        return "Registers ONE expense or income the owner said they made, e.g. 'gastei 25 no mercado no Nubank'. Call it "
                + "once per transaction. Pass the owner's own words for that single transaction, with the amount, the "
                + "item and the account if they said one. Never call it for a question.";
    }

    @Override
    public boolean writes() {
        return true;
    }

    @Override
    public Map<String, Object> parameters() {
        return object(Map.of("sentence", string("The owner's words for this one transaction, in their language")));
    }

    @Override
    public Object execute(JsonNode arguments, AgentContext context) {
        String sentence = text(arguments, "sentence").orElseThrow(() -> new IllegalArgumentException("sentence is required"));
        if (sentence.length() > 300)
            throw new IllegalArgumentException("sentence is too long");
        Outcome outcome;
        try {
            outcome = transactionCaptureService.capture(sentence, context.ownerId());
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
            case NotUnderstood ignored -> result.put("status", "NOT_UNDERSTOOD");
        }
        return result;
    }
}
