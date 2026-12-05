package com.pctheone.money_flow.services.statementimport;

import com.openai.client.OpenAIClient;
import com.openai.models.responses.EasyInputMessage;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.responses.ResponseInputContent;
import com.openai.models.responses.ResponseInputFile;
import com.openai.models.responses.ResponseInputImage;
import com.openai.models.responses.ResponseInputItem;
import com.openai.models.responses.ResponseInputText;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseOutputItem;
import com.openai.models.responses.ResponseOutputMessage;
import com.openai.models.responses.ResponseOutputText;
import com.pctheone.money_flow.utils.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

//---- PDF statements and photos/screenshots of a statement: the model reads the file and returns the lines as JSON.
//---- Less reliable than OFX/CSV, so the result is always checked against the balances printed on the statement:
//---- opening + lines = closing, and line by line when the statement shows a running balance.
@Service
public class AiStatementReader {

    private static final Logger log = LoggerFactory.getLogger(AiStatementReader.class);
    private static final Pattern MARKDOWN_FENCE = Pattern.compile("^```(json)?|```$");

    public enum Kind { PDF, IMAGE }

    @Lazy
    @Autowired
    OpenAIClient openAIClient;

    @Value("classpath:prompts/statement-reader.txt")
    Resource prompt;

    //---- Same model the app already uses for text; configurable (STATEMENT_READER_MODEL) to trade cost for accuracy on small print.
    @Value("${statement.reader-model:${STATEMENT_READER_MODEL:gpt-4o-mini}}")
    String model;

    //---- PDF by its magic bytes, images by magic bytes (PNG, JPEG, WEBP); anything else is for the text parsers.
    public static Optional<Kind> kindOf(byte[] bytes) {
        if (bytes == null || bytes.length < 12)
            return Optional.empty();
        if (bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F')
            return Optional.of(Kind.PDF);
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G')
            return Optional.of(Kind.IMAGE);
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8)
            return Optional.of(Kind.IMAGE);
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F' && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P')
            return Optional.of(Kind.IMAGE);
        return Optional.empty();
    }

    public ParsedStatement read(byte[] bytes, Kind kind) throws IOException {
        String instructions = new String(prompt.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String base64 = Base64.getEncoder().encodeToString(bytes);
        ResponseInputContent file = kind == Kind.PDF
                ? ResponseInputContent.ofInputFile(ResponseInputFile.builder()
                        .filename("extrato.pdf")
                        .fileData("data:application/pdf;base64," + base64)
                        .build())
                : ResponseInputContent.ofInputImage(ResponseInputImage.builder()
                        .detail(ResponseInputImage.Detail.HIGH)
                        .imageUrl("data:" + imageMime(bytes) + ";base64," + base64)
                        .build());
        ResponseInputContent ask = ResponseInputContent.ofInputText(ResponseInputText.builder().text("Extraia as movimentações deste extrato.").build());
        ResponseCreateParams params = ResponseCreateParams.builder()
                .model(model)
                .instructions(instructions)
                .inputOfResponse(List.of(ResponseInputItem.ofEasyInputMessage(EasyInputMessage.builder()
                        .role(EasyInputMessage.Role.USER)
                        .contentOfResponseInputMessageContentList(List.of(file, ask))
                        .build())))
                .maxOutputTokens(16000L)
                .build();
        String response;
        try {
            response = outputText(openAIClient.responses().create(params))
                    .orElseThrow(() -> new StatementParseException("Could not read the statement: try a clearer file, or CSV/OFX"));
        } catch (RuntimeException e) {
            if (e instanceof StatementParseException parse)
                throw parse;
            //---- The SDK's exception message may carry request details: log only its type.
            log.warn("Statement reader call failed: {}", e.getClass().getSimpleName());
            throw new IOException("Statement reader unavailable", e);
        }
        //---- Never log the response: it is the user's whole statement.
        log.info("Statement reader answered ({} chars, {}).", response.length(), kind);
        return parse(response, kind);
    }

    static ParsedStatement parse(String response, Kind kind) {
        JsonNode root;
        try {
            root = Json.MAPPER.readTree(MARKDOWN_FENCE.matcher(response.trim()).replaceAll(""));
        } catch (JacksonException e) {
            throw new StatementParseException("Could not read the statement: try a clearer file, or CSV/OFX");
        }
        if (root == null || !root.isObject() || root.hasNonNull("error") || !root.has("lines") || !root.get("lines").isArray())
            throw new StatementParseException(StatementParseException.Code.NOT_A_STATEMENT, "This file doesn't look like a bank statement");

        String currency = text(root, "currency").map(c -> c.toUpperCase(Locale.ROOT)).orElse(null);
        List<ParsedStatement.Line> lines = new ArrayList<>();
        List<BigDecimal> balances = new ArrayList<>();
        for (JsonNode item : root.get("lines")) {
            Optional<LocalDate> date = text(item, "date").flatMap(AiStatementReader::date);
            Optional<BigDecimal> amount = text(item, "amount").flatMap(StatementText::amount);
            if (date.isEmpty() || amount.isEmpty())
                throw new StatementParseException("Could not read every line of the statement: try a clearer file, or CSV/OFX");
            if (amount.get().signum() == 0)
                continue;
            lines.add(new ParsedStatement.Line(date.get(), text(item, "description").orElse(""), amount.get(), currency, null));
            balances.add(text(item, "balance").flatMap(StatementText::amount).orElse(null));
        }
        if (lines.isEmpty())
            throw new StatementParseException("The statement has no transactions");
        if (lines.size() > StatementParser.MAX_LINES)
            throw new StatementParseException(StatementParseException.Code.TOO_MANY_LINES, "The statement has more than " + StatementParser.MAX_LINES + " lines: export a shorter period");

        BigDecimal opening = text(root, "openingBalance").flatMap(StatementText::amount).orElse(null);
        BigDecimal closing = text(root, "closingBalance").flatMap(StatementText::amount).orElse(null);
        return new ParsedStatement(kind == Kind.PDF ? StatementFormat.PDF : StatementFormat.IMAGE, lines,
                reconcile(lines, balances, opening, closing), opening, closing, 0);
    }

    //---- OK only when something independent confirms the lines: totals, or the running balance. A model that skipped
    //---- or misread a line breaks at least one of them.
    static ParsedStatement.Reconciliation reconcile(List<ParsedStatement.Line> lines, List<BigDecimal> balances, BigDecimal opening, BigDecimal closing) {
        boolean checked = false;
        if (opening != null && closing != null) {
            BigDecimal sum = lines.stream().map(ParsedStatement.Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (opening.add(sum).compareTo(closing) != 0)
                return ParsedStatement.Reconciliation.MISMATCH;
            checked = true;
        }
        boolean allBalances = balances.stream().allMatch(b -> b != null);
        if (allBalances && balances.size() > 1) {
            //---- Statements list oldest or newest first; the running balance must work in one of the two directions.
            if (!chain(lines, balances, false) && !chain(lines, balances, true))
                return ParsedStatement.Reconciliation.MISMATCH;
            checked = true;
        }
        return checked ? ParsedStatement.Reconciliation.OK : ParsedStatement.Reconciliation.UNAVAILABLE;
    }

    private static boolean chain(List<ParsedStatement.Line> lines, List<BigDecimal> balances, boolean newestFirst) {
        for (int i = 1; i < lines.size(); i++) {
            boolean ok = newestFirst
                    ? balances.get(i).add(lines.get(i - 1).amount()).compareTo(balances.get(i - 1)) == 0
                    : balances.get(i - 1).add(lines.get(i).amount()).compareTo(balances.get(i)) == 0;
            if (!ok)
                return false;
        }
        return true;
    }

    private static Optional<String> text(JsonNode node, String field) {
        if (!node.hasNonNull(field))
            return Optional.empty();
        String value = node.get(field).isNumber() ? node.get(field).decimalValue().toPlainString() : node.get(field).asString().trim();
        return value.isEmpty() ? Optional.empty() : Optional.of(value);
    }

    private static Optional<LocalDate> date(String raw) {
        try {
            return Optional.of(LocalDate.parse(raw.length() >= 10 ? raw.substring(0, 10) : raw));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    //---- First text output, skipping reasoning items and refusals (same as OpenAITextClient, kept local on purpose).
    private static Optional<String> outputText(Response response) {
        return response.output().stream()
                .map(ResponseOutputItem::message)
                .flatMap(Optional::stream)
                .flatMap(message -> message.content().stream())
                .map(ResponseOutputMessage.Content::outputText)
                .flatMap(Optional::stream)
                .map(ResponseOutputText::text)
                .findFirst();
    }

    private static String imageMime(byte[] bytes) {
        if ((bytes[0] & 0xFF) == 0x89)
            return "image/png";
        if (bytes[0] == 'R')
            return "image/webp";
        return "image/jpeg";
    }
}
