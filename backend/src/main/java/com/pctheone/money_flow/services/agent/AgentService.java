package com.pctheone.money_flow.services.agent;

import com.openai.core.JsonValue;
import com.openai.models.responses.EasyInputMessage;
import com.openai.models.responses.FunctionTool;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.responses.ResponseFunctionToolCall;
import com.openai.models.responses.ResponseInputItem;
import com.openai.models.responses.ResponseOutputItem;
import com.openai.models.responses.ToolChoiceOptions;
import com.pctheone.money_flow.dto.CaptureResponseDTO;
import com.pctheone.money_flow.exceptions.InvalidDateRangeException;
import com.openai.models.responses.ResponseOutputMessage;
import com.openai.models.responses.ResponseOutputText;
import com.pctheone.money_flow.utils.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

//---- The voice agent (PCT-116): one model with the domain tools. It reads what it needs, registers what the owner
//---- said they spent, and answers in one or two spoken-friendly sentences. Every tool runs with the owner from the
//---- token; the model never picks whose data it reads.
@Service
public class AgentService {

    private static final Logger log = LoggerFactory.getLogger(AgentService.class);

    //---- Model rounds per message (each round may call several tools) and tool calls per message.
    static final int MAX_ROUNDS = 5;
    static final int MAX_TOOL_CALLS = 8;
    //---- Recent turns the PWA sends back so "e no mês passado?" makes sense.
    static final int MAX_HISTORY_TURNS = 6;
    static final int MAX_HISTORY_TEXT = 600;

    public enum Role { USER, ASSISTANT }

    public record Turn(Role role, String text) {}

    //---- interrupted: the model call failed after tools had already registered something. The registrations are
    //---- committed, so they go back to the PWA (with Undo) instead of a 502 that would invite a duplicate retry.
    public record Reply(String answer, List<CaptureResponseDTO.Transaction> registered, List<String> toolsUsed, boolean interrupted) {

        public Reply(String answer, List<CaptureResponseDTO.Transaction> registered, List<String> toolsUsed) {
            this(answer, registered, toolsUsed, false);
        }
    }

    @Value("${agent.model:gpt-4o-mini}")
    String model;

    @Value("classpath:prompts/agent.txt")
    Resource agentPrompt;

    @Autowired
    AgentModelClient modelClient;

    private final Map<String, AgentTool> tools;

    @Autowired
    public AgentService(List<AgentTool> tools) {
        this.tools = tools.stream().collect(Collectors.toMap(AgentTool::name, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    public Reply ask(Integer ownerId, String message, List<Turn> history, LocalDate today, String language) throws IOException {
        AgentContext context = new AgentContext(ownerId, today, ownerWords(message, history));
        String instructions = instructions(today, language);
        List<ResponseInputItem> input = new ArrayList<>(historyItems(history));
        input.add(message(EasyInputMessage.Role.USER, message));

        List<String> toolsUsed = new ArrayList<>();
        long tokens = 0;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            boolean lastRound = round == MAX_ROUNDS - 1 || toolsUsed.size() >= MAX_TOOL_CALLS;
            Response response;
            try {
                response = modelClient.create(params(instructions, input, lastRound));
            } catch (RuntimeException e) {
                if (context.registered().isEmpty())
                    throw e;
                log.error("Agent model call failed for owner {} after registering {} transaction(s): {}",
                        ownerId, context.registered().size(), e.getClass().getSimpleName());
                return new Reply(null, List.copyOf(context.registered()), List.copyOf(toolsUsed), true);
            }
            tokens += response.usage().map(usage -> usage.totalTokens()).orElse(0L);

            List<ResponseFunctionToolCall> calls = response.output().stream()
                    .map(ResponseOutputItem::functionCall).flatMap(Optional::stream).toList();
            if (calls.isEmpty() || lastRound) {
                //---- Never log the answer: it carries amounts.
                log.info("Agent answered owner {} after {} round(s), tools {}, {} tokens.", ownerId, round + 1, toolsUsed, tokens);
                String answer = firstOutputText(response).orElse("").trim();
                return new Reply(answer, List.copyOf(context.registered()), List.copyOf(toolsUsed));
            }
            for (ResponseFunctionToolCall call : calls) {
                input.add(ResponseInputItem.ofFunctionCall(call));
                String output = toolsUsed.size() >= MAX_TOOL_CALLS
                        ? "{\"error\": \"tool call limit reached, answer with what you have\"}"
                        : run(call, context);
                toolsUsed.add(call.name());
                input.add(ResponseInputItem.ofFunctionCallOutput(ResponseInputItem.FunctionCallOutput.builder()
                        .callId(call.callId()).output(output).build()));
            }
        }
        throw new IllegalStateException("unreachable");
    }

    //---- Errors the model can explain go back as {"error": ...}; nothing about other owners ever leaves a tool.
    String run(ResponseFunctionToolCall call, AgentContext context) {
        AgentTool tool = tools.get(call.name());
        if (tool == null)
            return "{\"error\": \"unknown tool\"}";
        if (tool.writes() && context.untrustedTextSeen())
            return "{\"error\": \"not allowed after reading transaction descriptions in this turn: ask the owner to say it again in a new message\"}";
        if (tool.returnsUntrustedText())
            context.markUntrustedTextSeen();
        try {
            JsonNode arguments = Json.MAPPER.readTree(call.arguments() == null || call.arguments().isBlank() ? "{}" : call.arguments());
            return Json.MAPPER.writeValueAsString(tool.execute(arguments, context));
        } catch (JacksonException e) {
            return "{\"error\": \"arguments are not valid JSON\"}";
        } catch (IllegalArgumentException | InvalidDateRangeException e) {
            return Json.MAPPER.writeValueAsString(Map.of("error", String.valueOf(e.getMessage())));
        } catch (RuntimeException e) {
            log.error("Agent tool {} failed for owner {}: {}", call.name(), context.ownerId(), e.getClass().getSimpleName());
            return "{\"error\": \"internal error\"}";
        }
    }

    private ResponseCreateParams params(String instructions, List<ResponseInputItem> input, boolean lastRound) {
        ResponseCreateParams.Builder builder = ResponseCreateParams.builder()
                .model(model)
                .instructions(instructions)
                .inputOfResponse(input)
                .store(false)
                .maxOutputTokens(600);
        for (AgentTool tool : tools.values())
            builder.addTool(functionTool(tool));
        //---- Out of rounds or tool calls: the tools stay declared (the history references them) but the model must answer.
        if (lastRound)
            builder.toolChoice(ToolChoiceOptions.NONE);
        return builder.build();
    }

    static FunctionTool functionTool(AgentTool tool) {
        FunctionTool.Parameters.Builder parameters = FunctionTool.Parameters.builder();
        tool.parameters().forEach((key, value) -> parameters.putAdditionalProperty(key, JsonValue.from(value)));
        return FunctionTool.builder()
                .name(tool.name())
                .description(tool.description())
                .parameters(parameters.build())
                .strict(true)
                .build();
    }

    String instructions(LocalDate today, String language) throws IOException {
        String template = new String(agentPrompt.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        Locale locale = "en".equalsIgnoreCase(language) ? Locale.ENGLISH : Locale.of("pt", "BR");
        String weekday = today.getDayOfWeek().getDisplayName(TextStyle.FULL, locale);
        return template.formatted(today, weekday, "en".equalsIgnoreCase(language) ? "English" : "Portuguese (Brazil)");
    }

    //---- This message plus the owner's previous one (the PWA keeps the history; a forged history only changes what
    //---- the owner themself is allowed to register, never someone else's data).
    static List<String> ownerWords(String message, List<Turn> history) {
        List<String> words = new ArrayList<>();
        words.add(message);
        if (history != null)
            history.stream()
                    .filter(turn -> turn != null && turn.role() == Role.USER && turn.text() != null && !turn.text().isBlank())
                    .reduce((first, second) -> second)
                    .ifPresent(turn -> words.add(turn.text().length() > MAX_HISTORY_TEXT ? turn.text().substring(0, MAX_HISTORY_TEXT) : turn.text()));
        return words;
    }

    static List<ResponseInputItem> historyItems(List<Turn> history) {
        if (history == null)
            return List.of();
        List<Turn> recent = history.stream()
                .filter(turn -> turn != null && turn.role() != null && turn.text() != null && !turn.text().isBlank())
                .toList();
        recent = recent.subList(Math.max(0, recent.size() - MAX_HISTORY_TURNS), recent.size());
        return recent.stream().map(turn -> message(
                turn.role() == Role.ASSISTANT ? EasyInputMessage.Role.ASSISTANT : EasyInputMessage.Role.USER,
                turn.text().length() > MAX_HISTORY_TEXT ? turn.text().substring(0, MAX_HISTORY_TEXT) : turn.text())).toList();
    }

    //---- Same reading as OpenAITextClient (kept here so this package does not depend on the bot's package).
    static Optional<String> firstOutputText(Response response) {
        return response.output().stream()
                .map(ResponseOutputItem::message)
                .flatMap(Optional::stream)
                .flatMap(message -> message.content().stream())
                .map(ResponseOutputMessage.Content::outputText)
                .flatMap(Optional::stream)
                .map(ResponseOutputText::text)
                .findFirst();
    }

    private static ResponseInputItem message(EasyInputMessage.Role role, String text) {
        return ResponseInputItem.ofEasyInputMessage(EasyInputMessage.builder().role(role).content(text).build());
    }
}
