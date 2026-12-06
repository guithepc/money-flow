package com.pctheone.money_flow.services.statementimport;

import com.pctheone.money_flow.dto.CategoryDTO;
import com.pctheone.money_flow.dto.StatementImportDTO;
import com.pctheone.money_flow.entities.AccountEntity;
import com.pctheone.money_flow.entities.CategoryRuleEntity;
import com.pctheone.money_flow.entities.StatementImportEntity;
import com.pctheone.money_flow.entities.StatementImportRowEntity;
import com.pctheone.money_flow.entities.StatementImportRowEntity.Action;
import com.pctheone.money_flow.entities.StatementImportRowEntity.CategorySource;
import com.pctheone.money_flow.entities.StatementImportRowEntity.SkipReason;
import com.pctheone.money_flow.entities.TransactionsEntity;
import com.pctheone.money_flow.enums.OperationTypeEnum;
import com.pctheone.money_flow.repositories.AccountRepository;
import com.pctheone.money_flow.repositories.CategoryRuleRepository;
import com.pctheone.money_flow.repositories.OwnerRepository;
import com.pctheone.money_flow.repositories.StatementImportRepository;
import com.pctheone.money_flow.repositories.StatementImportRowRepository;
import com.pctheone.money_flow.repositories.TransactionsRepository;
import com.pctheone.money_flow.services.CategoryService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

//---- Bank statement import (PCT-118): upload -> review (questions grouped by merchant) -> confirm.
//---- Nothing reaches `transactions` before confirm. Every answer is learned as a rule right away, so the next
//---- statement already knows it.
@Service
public class StatementImportService {

    private static final Logger log = LoggerFactory.getLogger(StatementImportService.class);

    static final int DUPLICATE_DAYS = 2;
    static final double DUPLICATE_MIN_SIMILARITY = 0.5;
    static final int HISTORY_DAYS = 400;
    static final int PENDING_TTL_DAYS = 7;
    static final int MAX_SUGGESTIONS = 4;

    @Autowired
    AccountRepository accountRepository;

    @Autowired
    OwnerRepository ownerRepository;

    @Autowired
    TransactionsRepository transactionsRepository;

    @Autowired
    StatementImportRepository importRepository;

    @Autowired
    StatementImportRowRepository rowRepository;

    @Autowired
    CategoryRuleRepository ruleRepository;

    @Autowired
    CategoryService categoryService;

    @Autowired
    StatementCategorizer categorizer;

    @Autowired
    AiStatementReader aiStatementReader;

    @Autowired
    Clock clock;

    @PersistenceContext
    EntityManager entityManager;

    //---- PDF/photo cost a model call, so the caller counts them against a daily quota before calling this.
    public static boolean needsModel(byte[] bytes) {
        return AiStatementReader.kindOf(bytes).isPresent();
    }

    //---- Called before the quota is spent: a wrong or foreign account must not cost a model call.
    @Transactional(readOnly = true)
    public void checkAccount(Integer ownerId, Integer accountId) {
        ownedAccount(accountId, ownerId);
    }

    @Transactional
    public StatementImportDTO upload(Integer ownerId, Integer accountId, byte[] bytes) throws IOException {
        AccountEntity account = ownedAccount(accountId, ownerId);
        Optional<AiStatementReader.Kind> kind = AiStatementReader.kindOf(bytes);
        ParsedStatement statement = kind.isPresent() ? aiStatementReader.read(bytes, kind.get()) : StatementParser.parse(bytes);

        String accountCurrency = account.getCurrency().name();
        List<ParsedStatement.Line> lines = statement.lines().stream()
                .filter(l -> l.currency() == null || l.currency().equals(accountCurrency))
                .toList();
        int otherCurrency = statement.lines().size() - lines.size();
        if (lines.isEmpty())
            throw new StatementParseException(StatementParseException.Code.CURRENCY_MISMATCH,
                    "The statement is in " + statement.lines().getFirst().currency() + " but the account is in " + accountCurrency);

        StatementImportEntity statementImport = new StatementImportEntity();
        statementImport.setOwnerId(ownerId);
        statementImport.setAccountId(accountId);
        statementImport.setFormat(statement.format().name());
        statementImport.setReconciliation(statement.reconciliation().name());
        //---- Balances printed for another currency would be meaningless for this account.
        statementImport.setOpeningBalance(otherCurrency == 0 ? statement.openingBalance() : null);
        statementImport.setClosingBalance(otherCurrency == 0 ? statement.closingBalance() : null);
        statementImport.setPeriodStart(lines.stream().map(ParsedStatement.Line::date).min(Comparator.naturalOrder()).orElse(null));
        statementImport.setPeriodEnd(lines.stream().map(ParsedStatement.Line::date).max(Comparator.naturalOrder()).orElse(null));
        statementImport.setTotalRows(lines.size());
        statementImport.setSkippedOtherCurrency(otherCurrency);
        statementImport.setCreatedAt(LocalDateTime.now(clock));
        importRepository.save(statementImport);

        String ownerName = ownerRepository.findById(ownerId).map(o -> o.getName()).orElse("");
        List<StatementImportRowEntity> rows = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            ParsedStatement.Line line = lines.get(i);
            StatementImportRowEntity row = new StatementImportRowEntity();
            row.setImportId(statementImport.getImportId());
            row.setPosition(i);
            row.setBookedOn(line.date());
            String description = line.description() == null || line.description().isBlank() ? "?" : line.description().trim().replaceAll("\\s+", " ");
            row.setDescription(cut(description, 255));
            row.setMerchantKey(cut(DescriptionNormalizer.normalize(description), 255));
            row.setAmount(line.amount().abs());
            row.setOperationType(line.amount().signum() < 0 ? OperationTypeEnum.EXPENSE : OperationTypeEnum.INCOME);
            boolean transfer = TransferDetector.isOwnTransfer(description, line.bankType(), ownerName);
            row.setAction(transfer ? Action.SKIP : Action.IMPORT);
            row.setSkipReason(transfer ? SkipReason.TRANSFER : null);
            rows.add(row);
        }

        List<TransactionsEntity> existing = existingAround(rows, ownerId, accountId);
        Set<Integer> matched = new HashSet<>();
        markDuplicates(rows, existing, matched);
        applyCategories(rows, ownerId);
        markTypedDuplicates(rows, existing, matched);
        rowRepository.saveAll(rows);
        log.info("Statement import {} created for owner {}: {} lines, format {}, reconciliation {}.",
                statementImport.getImportId(), ownerId, rows.size(), statement.format(), statement.reconciliation());
        return view(statementImport, account, rows, ownerId);
    }

    @Transactional(readOnly = true)
    public StatementImportDTO get(Integer ownerId, Integer importId) {
        StatementImportEntity statementImport = ownedImport(importId, ownerId);
        return view(statementImport, accountOf(statementImport), rowRepository.findByImportIdOrderByPositionAsc(importId), ownerId);
    }

    //---- The answer to a grouped question: every open line of that merchant and direction gets the category (or is
    //---- skipped). Lines already categorized, skipped or found duplicate keep their state. remember: learn a rule.
    @Transactional
    public StatementImportDTO answer(Integer ownerId, Integer importId, String merchantKey, OperationTypeEnum operationType, Integer categoryId, boolean skip, boolean remember) {
        StatementImportEntity statementImport = pendingImport(importId, ownerId);
        if (operationType != OperationTypeEnum.EXPENSE && operationType != OperationTypeEnum.INCOME)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "operationType must be EXPENSE or INCOME");
        List<StatementImportRowEntity> rows = rowRepository.findByImportIdAndMerchantKey(importId, merchantKey).stream()
                .filter(r -> r.getOperationType() == operationType && r.needsAnswer())
                .toList();
        if (rows.isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No open lines for this merchant in the import");
        CategoryDTO category = skip ? null : ownedCategory(categoryId, ownerId);
        if (category != null && !StatementCategorizer.fits(category, operationType))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Category type doesn't match these lines");
        for (StatementImportRowEntity row : rows) {
            if (skip)
                skip(row);
            else
                setCategory(statementImport, row, category.getCategoryId());
        }
        rowRepository.saveAll(rows);
        if (remember)
            learn(ownerId, merchantKey, operationType, skip ? null : category.getCategoryId());
        return get(ownerId, importId);
    }

    //---- One line: correct its category, skip it, or bring back a skipped duplicate/transfer (include).
    @Transactional
    public StatementImportDTO editRow(Integer ownerId, Integer importId, Integer rowId, Integer categoryId, boolean skip, boolean include, boolean remember) {
        StatementImportEntity statementImport = pendingImport(importId, ownerId);
        StatementImportRowEntity row = rowRepository.findByRowIdAndImportId(rowId, importId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Line not found"));
        if (skip) {
            skip(row);
        } else {
            if (include) {
                row.setAction(Action.IMPORT);
                row.setSkipReason(null);
            }
            if (categoryId != null) {
                CategoryDTO category = ownedCategory(categoryId, ownerId);
                if (!StatementCategorizer.fits(category, row.getOperationType()))
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Category type doesn't match this line");
                setCategory(statementImport, row, categoryId);
                if (remember)
                    learn(ownerId, row.getMerchantKey(), row.getOperationType(), categoryId);
            }
        }
        rowRepository.save(row);
        return get(ownerId, importId);
    }

    @Transactional
    public StatementImportDTO.ConfirmResult confirm(Integer ownerId, Integer importId, boolean acceptMismatch, boolean alignBalance) {
        StatementImportEntity statementImport = importRepository.findForUpdate(importId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Import not found"));
        if (statementImport.getStatus() != StatementImportEntity.Status.PENDING)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Import already " + statementImport.getStatus().name().toLowerCase());
        List<StatementImportRowEntity> rows = rowRepository.findByImportIdOrderByPositionAsc(importId);
        long open = rows.stream().filter(StatementImportRowEntity::needsAnswer).count();
        if (open > 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, open + " lines still need a category");
        if ("MISMATCH".equals(statementImport.getReconciliation()) && !acceptMismatch)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The statement balance doesn't add up: review it or confirm anyway");
        if (alignBalance && !canAlignBalance(statementImport))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This statement's closing balance can't be trusted to set the account balance");

        AccountEntity account = accountOf(statementImport);
        Integer accountId = account.getAccountId();
        BigDecimal delta = BigDecimal.ZERO;
        int imported = 0;
        int auto = 0;
        int user = 0;
        for (StatementImportRowEntity row : rows) {
            if (row.getAction() != Action.IMPORT)
                continue;
            if (row.getOperationType() == OperationTypeEnum.EXPENSE) {
                transactionsRepository.insertSingleExpense(ownerId, accountId, row.getCategoryId(), row.getDescription(), row.getBookedOn(), row.getAmount());
                delta = delta.subtract(row.getAmount());
            } else {
                transactionsRepository.insertSingleIncome(ownerId, accountId, row.getCategoryId(), row.getDescription(), row.getBookedOn(), row.getAmount());
                delta = delta.add(row.getAmount());
            }
            imported++;
            if (row.getCategorySource() == CategorySource.USER)
                user++;
            else
                auto++;
        }
        //---- Same bookkeeping as a typed transaction, so editing or deleting an imported one later stays consistent.
        if (delta.signum() != 0)
            accountRepository.incrementBalance(accountId, delta);
        //---- When the user set the opening balance by hand, the sum drifts from the bank: align with the statement.
        //---- The closing balance is the balance at the end of the statement period, so what the account moved after
        //---- that (typed this week while importing last month) is added on top instead of being wiped out.
        if (alignBalance) {
            BigDecimal target = statementImport.getClosingBalance().add(movedAfter(ownerId, accountId, statementImport.getPeriodEnd()));
            accountRepository.incrementBalance(accountId, target.subtract(currentBalance(accountId)));
        }

        statementImport.setImportedRows(imported);
        statementImport.setAutoCategorized(auto);
        statementImport.setUserCategorized(user);
        statementImport.setStatus(StatementImportEntity.Status.CONFIRMED);
        statementImport.setFinishedAt(LocalDateTime.now(clock));
        importRepository.save(statementImport);
        //---- Bank descriptions stay only in `transactions`; the review copy goes.
        rowRepository.deleteByImportId(importId);
        log.info("Statement import {} confirmed for owner {}: {} imported, {} automatic, {} answered, {} corrected.",
                importId, ownerId, imported, auto, user, statementImport.getCorrected());
        return new StatementImportDTO.ConfirmResult(imported, auto, user, statementImport.getCorrected(), currentBalance(accountId), account.getCurrency());
    }

    //---- Only a closing balance the app can trust: a deterministic file (OFX, CSV), or a PDF/photo whose lines the
    //---- statement's own balances confirmed. Never after a mismatch, and never from what the model alone read.
    static boolean canAlignBalance(StatementImportEntity statementImport) {
        if (statementImport.getClosingBalance() == null || statementImport.getPeriodEnd() == null)
            return false;
        String reconciliation = statementImport.getReconciliation();
        if ("MISMATCH".equals(reconciliation))
            return false;
        boolean readByModel = StatementFormat.PDF.name().equals(statementImport.getFormat()) || StatementFormat.IMAGE.name().equals(statementImport.getFormat());
        return !readByModel || "OK".equals(reconciliation);
    }

    //---- Signed sum of the account's transactions dated after the statement: income minus expenses.
    private BigDecimal movedAfter(Integer ownerId, Integer accountId, LocalDate periodEnd) {
        List<Object[]> sums = entityManager.createQuery(
                        "SELECT t.operationType, COALESCE(SUM(t.amount), 0) FROM TransactionsEntity t " +
                                "WHERE t.owner.ownerId = :ownerId AND t.account.accountId = :accountId AND t.timestamp > :periodEnd " +
                                "GROUP BY t.operationType", Object[].class)
                .setParameter("ownerId", ownerId).setParameter("accountId", accountId).setParameter("periodEnd", periodEnd)
                .getResultList();
        BigDecimal moved = BigDecimal.ZERO;
        for (Object[] sum : sums) {
            if (sum[0] == OperationTypeEnum.INCOME)
                moved = moved.add((BigDecimal) sum[1]);
            else if (sum[0] == OperationTypeEnum.EXPENSE)
                moved = moved.subtract((BigDecimal) sum[1]);
        }
        return moved;
    }

    @Transactional
    public void discard(Integer ownerId, Integer importId) {
        StatementImportEntity statementImport = pendingImport(importId, ownerId);
        statementImport.setStatus(StatementImportEntity.Status.DISCARDED);
        statementImport.setFinishedAt(LocalDateTime.now(clock));
        importRepository.save(statementImport);
        rowRepository.deleteByImportId(importId);
    }

    //---- Reviews nobody finished: their bank descriptions shouldn't stay around.
    @Scheduled(cron = "0 30 4 * * *")
    @Transactional
    public void deleteAbandoned() {
        int deleted = importRepository.deletePendingCreatedBefore(LocalDateTime.now(clock).minusDays(PENDING_TTL_DAYS));
        if (deleted > 0)
            log.info("Deleted {} abandoned statement imports.", deleted);
    }

    //---- The account's transactions around the statement period: what a line could be a duplicate of.
    private List<TransactionsEntity> existingAround(List<StatementImportRowEntity> rows, Integer ownerId, Integer accountId) {
        if (rows.isEmpty())
            return List.of();
        LocalDate from = rows.stream().map(StatementImportRowEntity::getBookedOn).min(Comparator.naturalOrder()).get().minusDays(DUPLICATE_DAYS);
        LocalDate to = rows.stream().map(StatementImportRowEntity::getBookedOn).max(Comparator.naturalOrder()).get().plusDays(DUPLICATE_DAYS);
        return entityManager.createQuery(
                        "SELECT t FROM TransactionsEntity t WHERE t.owner.ownerId = :ownerId AND t.account.accountId = :accountId " +
                                "AND t.timestamp BETWEEN :from AND :to", TransactionsEntity.class)
                .setParameter("ownerId", ownerId).setParameter("accountId", accountId)
                .setParameter("from", from).setParameter("to", to)
                .getResultList();
    }

    //---- A line that already exists (a previous import, or typed with the bank's wording): same direction and
    //---- amount, within DUPLICATE_DAYS, and the same or a similar description. Each existing transaction matches once.
    void markDuplicates(List<StatementImportRowEntity> rows, List<TransactionsEntity> existing, Set<Integer> matched) {
        //---- Exact matches first, so a near match can't take the transaction an exact one needs.
        for (boolean exactPass : new boolean[]{true, false}) {
            for (StatementImportRowEntity row : rows) {
                if (row.getSkipReason() == SkipReason.DUPLICATE)
                    continue;
                candidates(row, existing, exactPass ? 0 : DUPLICATE_DAYS, matched).stream()
                        .filter(t -> exactPass
                                ? DescriptionNormalizer.normalize(t.getDescription()).equals(row.getMerchantKey())
                                : DescriptionNormalizer.similarity(t.getDescription(), row.getDescription()) >= DUPLICATE_MIN_SIMILARITY)
                        .min(Comparator.comparingLong(t -> Math.abs(ChronoUnit.DAYS.between(t.getTimestamp(), row.getBookedOn()))))
                        .ifPresent(t -> markDuplicate(row, t, matched));
            }
        }
    }

    //---- What was said by voice rarely shares words with the bank text ("mercado" vs "PINGO DOCE LISBOA"). Once the
    //---- line has a category, a single unmatched transaction with the same amount, direction and category within
    //---- the window is most likely the same purchase. Lines without a category are never hidden this way.
    void markTypedDuplicates(List<StatementImportRowEntity> rows, List<TransactionsEntity> existing, Set<Integer> matched) {
        for (StatementImportRowEntity row : rows) {
            if (row.getAction() != Action.IMPORT || row.getCategoryId() == null)
                continue;
            List<TransactionsEntity> sameCategory = candidates(row, existing, DUPLICATE_DAYS, matched).stream()
                    .filter(t -> t.getCategory().getCategoryId().equals(row.getCategoryId()))
                    .toList();
            if (sameCategory.size() == 1)
                markDuplicate(row, sameCategory.getFirst(), matched);
        }
    }

    private static List<TransactionsEntity> candidates(StatementImportRowEntity row, List<TransactionsEntity> existing, int days, Set<Integer> matched) {
        return existing.stream()
                .filter(t -> !matched.contains(t.getTransactionsId()))
                .filter(t -> t.getOperationType() == row.getOperationType() && t.getAmount().compareTo(row.getAmount()) == 0)
                .filter(t -> Math.abs(ChronoUnit.DAYS.between(t.getTimestamp(), row.getBookedOn())) <= days)
                .toList();
    }

    private static void markDuplicate(StatementImportRowEntity row, TransactionsEntity t, Set<Integer> matched) {
        matched.add(t.getTransactionsId());
        row.setAction(Action.SKIP);
        row.setSkipReason(SkipReason.DUPLICATE);
        row.setDuplicateOf(t.getTransactionsId());
        row.setCategoryId(t.getCategory().getCategoryId());
        row.setCategorySource(null);
    }

    private void applyCategories(List<StatementImportRowEntity> rows, Integer ownerId) {
        List<StatementCategorizer.Candidate> candidates = rows.stream()
                .filter(r -> r.getAction() == Action.IMPORT)
                .map(r -> new StatementCategorizer.Candidate(r.getMerchantKey(), r.getDescription(), r.getOperationType()))
                .toList();
        if (candidates.isEmpty())
            return;
        Map<String, StatementCategorizer.Suggestion> suggestions = categorizer.categorize(ownerId, candidates, categoryService.listAllCategories(ownerId), history(ownerId));
        for (StatementImportRowEntity row : rows) {
            if (row.getAction() != Action.IMPORT)
                continue;
            StatementCategorizer.Suggestion suggestion = suggestions.get(row.getOperationType() + "|" + row.getMerchantKey());
            if (suggestion == null)
                continue;
            if (suggestion.skip()) {
                row.setAction(Action.SKIP);
                row.setSkipReason(SkipReason.TRANSFER);
                continue;
            }
            row.setCategoryId(suggestion.categoryId());
            row.setCategorySource(suggestion.source());
            row.setSuggestedCategoryId(suggestion.guessCategoryId());
        }
    }

    List<StatementCategorizer.PastTransaction> history(Integer ownerId) {
        List<Object[]> result = entityManager.createQuery(
                        "SELECT t.description, t.category.categoryId, t.operationType, COUNT(t) FROM TransactionsEntity t " +
                                "WHERE t.owner.ownerId = :ownerId AND t.timestamp >= :since " +
                                "GROUP BY t.description, t.category.categoryId, t.operationType", Object[].class)
                .setParameter("ownerId", ownerId)
                .setParameter("since", LocalDate.now(clock).minusDays(HISTORY_DAYS))
                .getResultList();
        return result.stream()
                .map(r -> new StatementCategorizer.PastTransaction((String) r[0], (Integer) r[1], (OperationTypeEnum) r[2], (Long) r[3]))
                .toList();
    }

    private void skip(StatementImportRowEntity row) {
        row.setAction(Action.SKIP);
        row.setSkipReason(SkipReason.USER);
    }

    //---- A user answer. Changing a category the system had already applied counts as a correction (metric).
    private void setCategory(StatementImportEntity statementImport, StatementImportRowEntity row, Integer categoryId) {
        boolean wasAutomatic = row.getCategoryId() != null && row.getCategorySource() != null && row.getCategorySource() != CategorySource.USER;
        boolean confirmsAutomatic = wasAutomatic && row.getCategoryId().equals(categoryId);
        if (wasAutomatic && !confirmsAutomatic)
            statementImport.setCorrected(statementImport.getCorrected() + 1);
        //---- Giving a category means "this is spending/income": a skipped line comes back.
        row.setAction(Action.IMPORT);
        row.setSkipReason(null);
        if (!confirmsAutomatic) {
            row.setCategoryId(categoryId);
            row.setCategorySource(CategorySource.USER);
        }
    }

    private void learn(Integer ownerId, String merchantKey, OperationTypeEnum operationType, Integer categoryId) {
        LocalDateTime now = LocalDateTime.now(clock);
        CategoryRuleEntity rule = ruleRepository.findByOwnerIdAndMerchantKeyAndOperationType(ownerId, merchantKey, operationType).orElseGet(() -> {
            CategoryRuleEntity created = new CategoryRuleEntity();
            created.setOwnerId(ownerId);
            created.setMerchantKey(merchantKey);
            created.setOperationType(operationType);
            created.setCreatedAt(now);
            return created;
        });
        rule.setCategoryId(categoryId);
        rule.setUpdatedAt(now);
        ruleRepository.save(rule);
    }

    private StatementImportDTO view(StatementImportEntity statementImport, AccountEntity account, List<StatementImportRowEntity> rows, Integer ownerId) {
        int toImport = 0, categorized = 0, needsAnswer = 0, duplicates = 0, transfers = 0, ignored = 0;
        for (StatementImportRowEntity row : rows) {
            if (row.getAction() == Action.IMPORT) {
                toImport++;
                if (row.getCategoryId() == null)
                    needsAnswer++;
                else
                    categorized++;
            } else if (row.getSkipReason() == SkipReason.DUPLICATE) {
                duplicates++;
            } else if (row.getSkipReason() == SkipReason.TRANSFER) {
                transfers++;
            } else {
                ignored++;
            }
        }
        StatementImportDTO.Summary summary = new StatementImportDTO.Summary(rows.size(), toImport, categorized, needsAnswer, duplicates, transfers, ignored, statementImport.getSkippedOtherCurrency());
        List<StatementImportDTO.Row> rowViews = rows.stream().map(r -> new StatementImportDTO.Row(r.getRowId(), r.getBookedOn(), r.getDescription(), r.getMerchantKey(),
                r.getAmount(), r.getOperationType(), r.getAction().name(), r.getSkipReason() == null ? null : r.getSkipReason().name(), r.getCategoryId(),
                r.getCategorySource() == null ? null : r.getCategorySource().name(), r.getSuggestedCategoryId(), r.getDuplicateOf())).toList();
        return new StatementImportDTO(statementImport.getImportId(), account.getAccountId(), account.getDescription(), account.getCurrency(), statementImport.getFormat(),
                statementImport.getStatus().name(), statementImport.getReconciliation(), statementImport.getOpeningBalance(), statementImport.getClosingBalance(), canAlignBalance(statementImport),
                statementImport.getPeriodStart(), statementImport.getPeriodEnd(), summary, questions(rows, ownerId), rowViews);
    }

    //---- Lines still without a category, grouped by merchant and direction, the most frequent first.
    private List<StatementImportDTO.Question> questions(List<StatementImportRowEntity> rows, Integer ownerId) {
        Map<String, List<StatementImportRowEntity>> groups = rows.stream()
                .filter(StatementImportRowEntity::needsAnswer)
                .collect(Collectors.groupingBy(r -> r.getOperationType() + "|" + r.getMerchantKey(), LinkedHashMap::new, Collectors.toList()));
        if (groups.isEmpty())
            return List.of();
        Map<OperationTypeEnum, List<Integer>> popular = popularCategories(ownerId);
        List<StatementImportDTO.Question> questions = new ArrayList<>();
        for (List<StatementImportRowEntity> group : groups.values()) {
            StatementImportRowEntity first = group.getFirst();
            List<Integer> suggestions = new ArrayList<>();
            group.stream().map(StatementImportRowEntity::getSuggestedCategoryId).filter(Objects::nonNull).findFirst().ifPresent(suggestions::add);
            for (Integer id : popular.getOrDefault(first.getOperationType(), List.of()))
                if (suggestions.size() < MAX_SUGGESTIONS && !suggestions.contains(id))
                    suggestions.add(id);
            BigDecimal total = group.stream().map(StatementImportRowEntity::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            questions.add(new StatementImportDTO.Question(first.getMerchantKey(), first.getDescription(), first.getOperationType(), group.size(), total, suggestions));
        }
        questions.sort(Comparator.comparingInt(StatementImportDTO.Question::count).reversed());
        return questions;
    }

    //---- The owner's most used categories per direction, then the rest of their categories of that type.
    private Map<OperationTypeEnum, List<Integer>> popularCategories(Integer ownerId) {
        Map<String, Long> usage = new HashMap<>();
        for (StatementCategorizer.PastTransaction past : history(ownerId))
            usage.merge(past.type() + "|" + past.categoryId(), past.count(), Long::sum);
        Map<OperationTypeEnum, List<Integer>> result = new HashMap<>();
        List<CategoryDTO> categories = categoryService.listAllCategories(ownerId);
        for (OperationTypeEnum type : List.of(OperationTypeEnum.EXPENSE, OperationTypeEnum.INCOME)) {
            result.put(type, categories.stream()
                    .filter(c -> StatementCategorizer.fits(c, type))
                    .sorted(Comparator.comparingLong((CategoryDTO c) -> usage.getOrDefault(type + "|" + c.getCategoryId(), 0L)).reversed())
                    .map(CategoryDTO::getCategoryId)
                    .toList());
        }
        return result;
    }

    private AccountEntity ownedAccount(Integer accountId, Integer ownerId) {
        if (accountId == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the account of the statement");
        return accountRepository.findByAccountIdAndOwnerOwnerId(accountId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Account does not belong to the authenticated user"));
    }

    private AccountEntity accountOf(StatementImportEntity statementImport) {
        return ownedAccount(statementImport.getAccountId(), statementImport.getOwnerId());
    }

    private StatementImportEntity ownedImport(Integer importId, Integer ownerId) {
        return importRepository.findByImportIdAndOwnerId(importId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Import not found"));
    }

    private StatementImportEntity pendingImport(Integer importId, Integer ownerId) {
        StatementImportEntity statementImport = ownedImport(importId, ownerId);
        if (statementImport.getStatus() != StatementImportEntity.Status.PENDING)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Import already " + statementImport.getStatus().name().toLowerCase());
        return statementImport;
    }

    private CategoryDTO ownedCategory(Integer categoryId, Integer ownerId) {
        if (categoryId == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a category or skip");
        return categoryService.listAllCategories(ownerId).stream()
                .filter(c -> c.getCategoryId() == categoryId)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
    }

    private BigDecimal currentBalance(Integer accountId) {
        return accountRepository.findById(accountId).map(AccountEntity::getBalance).orElse(BigDecimal.ZERO);
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
