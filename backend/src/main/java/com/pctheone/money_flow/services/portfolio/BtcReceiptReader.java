package com.pctheone.money_flow.services.portfolio;

import com.openai.client.OpenAIClient;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.responses.ResponseInputImage;
import com.openai.models.responses.ResponseInputItem;
import com.pctheone.money_flow.dto.BtcReceiptDTO;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.MovementKindEnum;
import com.pctheone.money_flow.services.capture.OpenAITextClient;
import com.pctheone.money_flow.utils.Json;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

//---- Reads a screenshot of an exchange receipt ("Compra de BTC", "Venda de BTC") with a vision model and
//---- returns its fields for the owner to confirm. Nothing is saved here: the PWA shows the form filled in.
@Slf4j
@Service
public class BtcReceiptReader {

    static final String INSTRUCTIONS = """
            You read screenshots of Bitcoin buy or sell receipts from exchanges and banks (Brazilian or European apps).
            Answer with one JSON object only, no markdown, with these keys:
            "is_receipt": true if the image is a receipt of a single BTC buy or sell, else false;
            "kind": "BUY" or "SELL";
            "currency": "BRL" or "EUR" (the money side, from R$ or €);
            "executed_at": date and time of the operation as printed, ISO "yyyy-MM-ddTHH:mm" (no time zone);
            "total": total of the transaction, the money that left (buy) or arrived (sell), fees included;
            "applied": the value that went into Bitcoin itself ("Valor aplicado");
            "fee": the fee ("Taxa"), 0 if the receipt says there is none;
            "btc_quantity": amount of BTC;
            "price": price of 1 BTC in that currency ("Preço de compra" / "Preço de venda").
            Write numbers as plain decimals with a dot and no thousands separator: "R$ 19.880,00" is "19880.00",
            "0,05397513 BTC" is "0.05397513". Use null for anything the image does not show. Never guess a value.
            """;

    private final String model;

    @Lazy
    @Autowired
    OpenAIClient openAIClient;

    public BtcReceiptReader(@Value("${portfolio.receipt-model:gpt-4o-mini}") String model) {
        this.model = model;
    }

    //---- Empty when the image is not a BTC receipt or the model answer cannot be used.
    public Optional<BtcReceiptDTO> read(byte[] image, String contentType) {
        String dataUrl = "data:" + contentType + ";base64," + Base64.getEncoder().encodeToString(image);
        ResponseInputItem message = ResponseInputItem.ofMessage(ResponseInputItem.Message.builder()
                .role(ResponseInputItem.Message.Role.USER)
                .addInputTextContent("Read this receipt.")
                .addContent(ResponseInputImage.builder().imageUrl(dataUrl).detail(ResponseInputImage.Detail.HIGH).build())
                .build());
        ResponseCreateParams params = ResponseCreateParams.builder()
                .model(model)
                .instructions(INSTRUCTIONS)
                .inputOfResponse(List.of(message))
                .build();
        return OpenAITextClient.firstOutputText(openAIClient.responses().create(params)).flatMap(BtcReceiptReader::parse);
    }

    static Optional<BtcReceiptDTO> parse(String answer) {
        try {
            String json = answer.strip();
            if (json.startsWith("```")) {
                json = json.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("\\s*```$", "");
            }
            JsonNode node = Json.MAPPER.readTree(json);
            if (!node.path("is_receipt").asBoolean(false)) {
                return Optional.empty();
            }
            MovementKindEnum kind = switch (text(node, "kind")) {
                case "BUY" -> MovementKindEnum.CONTRIBUTION;
                case "SELL" -> MovementKindEnum.WITHDRAWAL;
                case null, default -> null;
            };
            CurrencyEnum currency = switch (text(node, "currency")) {
                case "BRL" -> CurrencyEnum.BRL;
                case "EUR" -> CurrencyEnum.EUR;
                case null, default -> null;
            };
            LocalDateTime executedAt = null;
            String when = text(node, "executed_at");
            if (when != null) {
                try {
                    executedAt = LocalDateTime.parse(when.length() > 16 ? when.substring(0, 16) : when);
                } catch (Exception e) {
                    log.info("Receipt date not understood: {}", when);
                }
            }
            return Optional.of(new BtcReceiptDTO(kind, currency, executedAt, decimal(node, "total"), decimal(node, "applied"),
                    decimal(node, "fee"), decimal(node, "btc_quantity"), decimal(node, "price")));
        } catch (Exception e) {
            log.warn("Receipt answer could not be parsed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private static String text(JsonNode node, String key) {
        JsonNode value = node.path(key);
        return value.isNull() || value.isMissingNode() ? null : value.asString().strip();
    }

    //---- Non-negative decimals only; anything else is treated as not shown.
    private static BigDecimal decimal(JsonNode node, String key) {
        String raw = text(node, key);
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            BigDecimal value = new BigDecimal(raw.replace(",", "."));
            return value.signum() < 0 ? null : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
