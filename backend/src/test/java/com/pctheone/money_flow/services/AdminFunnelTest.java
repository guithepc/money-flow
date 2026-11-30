package com.pctheone.money_flow.services;

import com.pctheone.money_flow.dto.AdminFunnelDTO;
import com.pctheone.money_flow.entities.OwnerEntity;
import com.pctheone.money_flow.enums.CategoryTypeEnum;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.OnboardingStepEnum;
import com.pctheone.money_flow.repositories.OwnerRepository;
import com.pctheone.money_flow.services.impl.AccountServiceImpl;
import com.pctheone.money_flow.services.impl.CategoryServiceImpl;
import com.pctheone.money_flow.services.impl.TransactionsServiceImpl;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

//---- Same shared local DB as AdminMetricsTest: every assertion is a delta (before vs after).
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({CategoryServiceImpl.class, AccountServiceImpl.class, TransactionsServiceImpl.class, AdminFunnelService.class})
public class AdminFunnelTest {

    @Autowired
    OwnerRepository ownerRepository;

    @Autowired
    CategoryService categoryService;

    @Autowired
    AccountService accountService;

    @Autowired
    TransactionsService transactionsService;

    @Autowired
    AdminFunnelService service;

    @Autowired
    EntityManager entityManager;

    //---- Linear scenario: an owner who stops right after linking Telegram shows up in "vinculou", not further.
    @Test
    void ownerWhoStoppedAfterLinkingTelegram() {
        AdminFunnelDTO before = service.collect();

        createOwner(randomChatId(), OnboardingStepEnum.LANGUAGE);

        AdminFunnelDTO after = service.collect();
        assertDelta(before.total(), after.total(), 1, 1, 0, 0);
        assertDelta(currentWeek(before), currentWeek(after), 1, 1, 0, 0);
    }

    @Test
    void ownerWhoRegisteredTheFirstTransaction() {
        AdminFunnelDTO before = service.collect();

        Integer owner = createOwner(null, OnboardingStepEnum.DONE);
        registerExpense(owner);

        AdminFunnelDTO after = service.collect();
        assertDelta(before.total(), after.total(), 1, 0, 1, 1);
        assertDelta(currentWeek(before), currentWeek(after), 1, 0, 1, 1);
        //---- Signed up and transacted moments ago: the median of the current week cannot be large.
        Assertions.assertNotNull(currentWeek(after).medianHoursToFirstTransaction());
    }

    @Test
    void returnedNextWeekCountsOnlyTransactionsBetweenDay7And14() {
        AdminFunnelDTO before = service.collect();

        Integer returned = createOwner(randomChatId(), OnboardingStepEnum.DONE);
        Integer account = registerExpense(returned);
        signedUpDaysAgo(returned, 20);
        transactionsRegisteredDaysAgo(returned, 20);
        registerExpense(returned, account);
        transactionsRegisteredDaysAgo(returned, 10, 1);

        Integer onlyFirstWeek = createOwner(randomChatId(), OnboardingStepEnum.DONE);
        registerExpense(onlyFirstWeek);
        signedUpDaysAgo(onlyFirstWeek, 20);
        transactionsRegisteredDaysAgo(onlyFirstWeek, 19);

        AdminFunnelDTO after = service.collect();
        Assertions.assertEquals(before.total().signedUp() + 2, after.total().signedUp());
        Assertions.assertEquals(before.total().returnEligible() + 2, after.total().returnEligible());
        Assertions.assertEquals(before.total().returnedNextWeek() + 1, after.total().returnedNextWeek());
    }

    @Test
    void recentSignupsAreNotEligibleForReturn() {
        AdminFunnelDTO before = service.collect();

        Integer owner = createOwner(null, OnboardingStepEnum.DONE);
        registerExpense(owner);

        AdminFunnelDTO after = service.collect();
        Assertions.assertEquals(before.total().returnEligible(), after.total().returnEligible());
    }

    private void assertDelta(AdminFunnelDTO.Cohort before, AdminFunnelDTO.Cohort after,
                             long signedUp, long linked, long onboarded, long firstTransaction) {
        Assertions.assertEquals(before.signedUp() + signedUp, after.signedUp(), "signedUp");
        Assertions.assertEquals(before.linkedTelegram() + linked, after.linkedTelegram(), "linkedTelegram");
        Assertions.assertEquals(before.finishedOnboarding() + onboarded, after.finishedOnboarding(), "finishedOnboarding");
        Assertions.assertEquals(before.firstTransaction() + firstTransaction, after.firstTransaction(), "firstTransaction");
    }

    //---- Newest week first; the current week may not exist yet before the test's inserts.
    private AdminFunnelDTO.Cohort currentWeek(AdminFunnelDTO funnel) {
        String week = (String) entityManager.createNativeQuery("SELECT date_trunc('week', now())::date::text").getSingleResult();
        return funnel.weeks().stream().filter(c -> c.week().equals(week)).findFirst()
                .orElse(new AdminFunnelDTO.Cohort(week, 0, 0, 0, 0, 0, 0, null));
    }

    private Integer createOwner(Long chatId, OnboardingStepEnum step) {
        String email = "funnel-" + UUID.randomUUID() + "@funnel.test";
        OwnerEntity entity = ownerRepository.save(new OwnerEntity(null, "f", email, chatId, "x".repeat(60), null, null, null, step, null, null, null, null));
        ownerRepository.flush();
        return entity.getOwnerId();
    }

    private Integer registerExpense(Integer owner) {
        Integer account = accountService.addAccount("Nubank", BigDecimal.TEN, CurrencyEnum.BRL, owner).getAccountId();
        categoryService.addCategory("mercado", CategoryTypeEnum.EXPENSE, owner);
        registerExpense(owner, account);
        return account;
    }

    private void registerExpense(Integer owner, Integer account) {
        transactionsService.registerExpense(owner, "mercado", account, "30", "carne");
    }

    private void signedUpDaysAgo(Integer owner, int days) {
        entityManager.createNativeQuery("UPDATE owner SET created_at = now() - make_interval(days => :days) WHERE owner_id = :owner")
                .setParameter("days", days).setParameter("owner", owner).executeUpdate();
    }

    private void transactionsRegisteredDaysAgo(Integer owner, int days) {
        transactionsRegisteredDaysAgo(owner, days, Integer.MAX_VALUE);
    }

    //---- Moves the newest `limit` transactions of the owner.
    private void transactionsRegisteredDaysAgo(Integer owner, int days, int limit) {
        entityManager.createNativeQuery("""
                        UPDATE transactions SET created_at = now() - make_interval(days => :days)
                        WHERE transactions_id IN (SELECT transactions_id FROM transactions WHERE owner_id = :owner
                                                  ORDER BY transactions_id DESC LIMIT :limit)""")
                .setParameter("days", days).setParameter("owner", owner).setParameter("limit", limit).executeUpdate();
    }

    private long randomChatId() {
        return ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE);
    }
}
