package com.pctheone.money_flow.services.statementimport;

import com.pctheone.money_flow.dto.CategoryDTO;
import com.pctheone.money_flow.entities.CategoryRuleEntity;
import com.pctheone.money_flow.entities.StatementImportRowEntity.CategorySource;
import com.pctheone.money_flow.enums.CategoryTypeEnum;
import com.pctheone.money_flow.enums.OperationTypeEnum;
import com.pctheone.money_flow.repositories.CategoryRuleRepository;
import com.pctheone.money_flow.services.capture.OpenAITextClient;
import com.pctheone.money_flow.utils.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

//---- Categorization in layers, cheapest first (PCT-118):
//----   1. rules the user taught ("PINGO DOCE" -> Mercado), exact or prefix match on the merchant key;
//----   2. the user's own history: past transactions with the same merchant key, when they agree;
//----   3. the LLM, with the user's categories and a few of their own examples; applied only when it is sure;
//----   4. anything else becomes a question, with the LLM's guess offered first.
//---- Stands in for the vector search of the issue: same idea (look at what the user already categorized) without
//---- pgvector in the database.
@Service
public class StatementCategorizer {

    private static final Logger log = LoggerFactory.getLogger(StatementCategorizer.class);

    static final double LLM_MIN_CONFIDENCE = 0.8;
    static final double HISTORY_MIN_AGREEMENT = 0.7;
    static final int LLM_BATCH = 60;
    static final int LLM_MAX_BATCHES = 3;
    static final int EXAMPLES = 25;

    private static final Pattern MARKDOWN_FENCE = Pattern.compile("^```(json)?|```$");

    public record Candidate(String merchantKey, String description, OperationTypeEnum type) {
        String id() {
            return type + "|" + merchantKey;
        }
    }

    //---- categoryId set = apply it. skip = a rule says this merchant is a transfer. guessCategoryId = offer first.
    public record Suggestion(Integer categoryId, CategorySource source, boolean skip, Integer guessCategoryId) {
        static Suggestion none(Integer guess) {
            return new Suggestion(null, null, false, guess);
        }
    }

    //---- A past transaction as the history layer sees it.
    public record PastTransaction(String description, Integer categoryId, OperationTypeEnum type, long count) {}

    @Autowired
    CategoryRuleRepository categoryRuleRepository;

    @Autowired
    OpenAITextClient openAITextClient;

    @Value("classpath:prompts/statement-categorizer.txt")
    Resource prompt;

    //---- Keyed by Candidate.id(). Never throws because of the LLM: if it fails, its candidates become questions.
    public Map<String, Suggestion> categorize(Integer ownerId, Collection<Candidate> candidates, List<CategoryDTO> categories, List<PastTransaction> history) {
        Map<Integer, CategoryDTO> byId = new HashMap<>();
        categories.forEach(c -> byId.put(c.getCategoryId(), c));
        Map<String, Candidate> unique = new LinkedHashMap<>();
        candidates.forEach(c -> unique.putIfAbsent(c.id(), c));

        Map<String, Suggestion> result = new HashMap<>();
        List<CategoryRuleEntity> rules = categoryRuleRepository.findByOwnerId(ownerId);
        Map<String, Integer> fromHistory = historyVotes(history);
        List<Candidate> forLlm = new ArrayList<>();

        for (Candidate candidate : unique.values()) {
            Optional<CategoryRuleEntity> rule = matchRule(rules, candidate.merchantKey(), candidate.type());
            if (rule.isPresent()) {
                Integer categoryId = rule.get().getCategoryId();
                if (categoryId == null) {
                    result.put(candidate.id(), new Suggestion(null, CategorySource.RULE, true, null));
                    continue;
                }
                if (fits(byId.get(categoryId), candidate.type())) {
                    result.put(candidate.id(), new Suggestion(categoryId, CategorySource.RULE, false, categoryId));
                    continue;
                }
            }
            Integer historic = fromHistory.get(candidate.id());
            if (historic != null && fits(byId.get(historic), candidate.type())) {
                result.put(candidate.id(), new Suggestion(historic, CategorySource.HISTORY, false, historic));
                continue;
            }
            forLlm.add(candidate);
        }

        for (int start = 0, batches = 0; start < forLlm.size(); start += LLM_BATCH, batches++) {
            List<Candidate> batch = forLlm.subList(start, Math.min(forLlm.size(), start + LLM_BATCH));
            Map<String, Suggestion> answered = batches < LLM_MAX_BATCHES ? askLlm(ownerId, batch, categories, history) : Map.of();
            for (Candidate candidate : batch)
                result.put(candidate.id(), answered.getOrDefault(candidate.id(), Suggestion.none(null)));
        }
        return result;
    }

    //---- Only rules of the line's direction. Exact key first, then the longest rule that is a whole-word prefix ("PINGO DOCE" covers "PINGO DOCE LISBOA").
    static Optional<CategoryRuleEntity> matchRule(List<CategoryRuleEntity> rules, String merchantKey, OperationTypeEnum type) {
        CategoryRuleEntity best = null;
        for (CategoryRuleEntity rule : rules) {
            if (rule.getOperationType() != type)
                continue;
            String key = rule.getMerchantKey();
            if (key.equals(merchantKey))
                return Optional.of(rule);
            if (merchantKey.startsWith(key + " ") && (best == null || key.length() > best.getMerchantKey().length()))
                best = rule;
        }
        return Optional.ofNullable(best);
    }

    //---- id -> category the user picked for that merchant at least HISTORY_MIN_AGREEMENT of the time.
    static Map<String, Integer> historyVotes(List<PastTransaction> history) {
        Map<String, Map<Integer, Long>> votes = new HashMap<>();
        for (PastTransaction past : history) {
            if (past.type() != OperationTypeEnum.EXPENSE && past.type() != OperationTypeEnum.INCOME)
                continue;
            String id = past.type() + "|" + DescriptionNormalizer.normalize(past.description());
            votes.computeIfAbsent(id, k -> new HashMap<>()).merge(past.categoryId(), past.count(), Long::sum);
        }
        Map<String, Integer> winners = new HashMap<>();
        votes.forEach((id, counts) -> {
            long total = counts.values().stream().mapToLong(Long::longValue).sum();
            counts.entrySet().stream().max(Map.Entry.comparingByValue())
                    .filter(top -> (double) top.getValue() / total >= HISTORY_MIN_AGREEMENT)
                    .ifPresent(top -> winners.put(id, top.getKey()));
        });
        return winners;
    }

    static boolean fits(CategoryDTO category, OperationTypeEnum type) {
        if (category == null)
            return false;
        return category.getType() == (type == OperationTypeEnum.INCOME ? CategoryTypeEnum.INCOME : CategoryTypeEnum.EXPENSE);
    }

    private Map<String, Suggestion> askLlm(Integer ownerId, List<Candidate> batch, List<CategoryDTO> categories, List<PastTransaction> history) {
        try {
            String template = new String(prompt.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String instructions = String.format(template, list(categories, CategoryTypeEnum.EXPENSE), list(categories, CategoryTypeEnum.INCOME), examples(categories, history));
            ArrayNode input = Json.MAPPER.createArrayNode();
            for (Candidate candidate : batch) {
                ObjectNode item = input.addObject();
                item.put("key", candidate.merchantKey());
                item.put("type", candidate.type().name());
                item.put("text", candidate.description());
            }
            Optional<String> response = openAITextClient.complete(instructions, Json.MAPPER.writeValueAsString(input));
            //---- Never log the response: it repeats the user's bank descriptions.
            log.info("Statement categorizer answered for owner {} ({} merchants).", ownerId, batch.size());
            return response.map(r -> parseLlm(r, batch, categories)).orElse(Map.of());
        } catch (IOException | RuntimeException e) {
            log.warn("Statement categorizer unavailable for owner {}: {}", ownerId, e.getClass().getSimpleName());
            return Map.of();
        }
    }

    static Map<String, Suggestion> parseLlm(String response, List<Candidate> batch, List<CategoryDTO> categories) {
        Map<String, Suggestion> result = new HashMap<>();
        JsonNode root;
        try {
            root = Json.MAPPER.readTree(MARKDOWN_FENCE.matcher(response.trim()).replaceAll(""));
        } catch (JacksonException e) {
            return result;
        }
        JsonNode items = root != null && root.isObject() ? root.get("items") : root;
        if (items == null || !items.isArray())
            return result;
        for (JsonNode item : items) {
            String key = item.hasNonNull("key") ? item.get("key").asString() : null;
            String name = item.hasNonNull("category") ? item.get("category").asString().trim() : null;
            double confidence = item.hasNonNull("confidence") ? item.get("confidence").asDouble() : 0;
            if (key == null || name == null)
                continue;
            for (Candidate candidate : batch) {
                if (!candidate.merchantKey().equals(key))
                    continue;
                categories.stream()
                        .filter(c -> c.getCategoryDescription().equalsIgnoreCase(name) && fits(c, candidate.type()))
                        .findFirst()
                        .ifPresent(c -> result.put(candidate.id(), confidence >= LLM_MIN_CONFIDENCE
                                ? new Suggestion(c.getCategoryId(), CategorySource.LLM, false, c.getCategoryId())
                                : Suggestion.none(c.getCategoryId())));
            }
        }
        return result;
    }

    private static String list(List<CategoryDTO> categories, CategoryTypeEnum type) {
        StringBuilder text = new StringBuilder();
        for (CategoryDTO c : categories)
            if (c.getType() == type)
                text.append("- ").append(c.getCategoryDescription()).append("\n");
        return text.isEmpty() ? "(nenhuma)\n" : text.toString();
    }

    //---- The most frequent past descriptions, so the model copies how this user categorizes.
    private static String examples(List<CategoryDTO> categories, List<PastTransaction> history) {
        Map<Integer, String> names = new HashMap<>();
        categories.forEach(c -> names.put(c.getCategoryId(), c.getCategoryDescription()));
        StringBuilder text = new StringBuilder();
        history.stream()
                .sorted((a, b) -> Long.compare(b.count(), a.count()))
                .filter(p -> names.containsKey(p.categoryId()))
                .limit(EXAMPLES)
                .forEach(p -> text.append("- ").append(p.description().toUpperCase(Locale.ROOT)).append(" → ").append(names.get(p.categoryId())).append("\n"));
        return text.isEmpty() ? "(nenhum ainda)\n" : text.toString();
    }
}
