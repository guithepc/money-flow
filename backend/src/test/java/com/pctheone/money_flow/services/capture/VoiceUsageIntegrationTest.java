package com.pctheone.money_flow.services.capture;

import com.pctheone.money_flow.entities.OwnerEntity;
import com.pctheone.money_flow.enums.OnboardingStepEnum;
import com.pctheone.money_flow.repositories.OwnerRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

//---- Daily voice limit (#27) against a real database (Flyway V9, atomic upsert).
@SpringBootTest(properties = {
        "jwt.secret=tmpGFRC21ovxZhKhbd11YOC3Kw8YDyg5KcBb1dlMY0c=",
        "jwt.expiration=3600000",
        "voice.daily-limit=20"
})
public class VoiceUsageIntegrationTest {

    @Autowired
    VoiceUsageService voiceUsageService;

    @Autowired
    OwnerRepository ownerRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    List<Integer> ownerIds = new ArrayList<>();
    Clock originalClock;

    @BeforeEach
    void setUp() {
        originalClock = voiceUsageService.clock;
    }

    @AfterEach
    void cleanUp() {
        voiceUsageService.clock = originalClock;
        for (Integer ownerId : ownerIds) {
            jdbcTemplate.update("DELETE FROM category WHERE owner_id = ?", ownerId);
            jdbcTemplate.update("DELETE FROM owner WHERE owner_id = ?", ownerId);
        }
    }

    @Test
    void quotaIsPerOwner() {
        OwnerEntity a = owner(OnboardingStepEnum.DONE);
        OwnerEntity b = owner(OnboardingStepEnum.DONE);

        for (int i = 1; i <= 20; i++)
            Assertions.assertTrue(voiceUsageService.consume(a.getOwnerId()).allowed(), "message " + i);
        Assertions.assertFalse(voiceUsageService.consume(a.getOwnerId()).allowed());

        VoiceUsageService.Quota quotaB = voiceUsageService.consume(b.getOwnerId());
        Assertions.assertTrue(quotaB.allowed());
        Assertions.assertEquals(1, quotaB.used());
        Assertions.assertEquals(19, quotaB.remaining());
    }

    @Test
    void textAndVoiceHaveSeparateCounters() {
        OwnerEntity owner = owner(OnboardingStepEnum.DONE);
        for (int i = 0; i < 21; i++)
            voiceUsageService.consume(owner.getOwnerId());
        Assertions.assertFalse(voiceUsageService.consume(owner.getOwnerId()).allowed());

        VoiceUsageService.Quota text = voiceUsageService.consumeText(owner.getOwnerId());

        Assertions.assertTrue(text.allowed());
        Assertions.assertEquals(1, text.used());
        Assertions.assertEquals(22, usedToday(owner));
    }

    @Test
    void quotaResetsAtMidnightInLisbon() {
        OwnerEntity owner = owner(OnboardingStepEnum.DONE);
        //---- 22:59 UTC = 23:59 in Lisbon (summer time) on the 23rd; 23:00 UTC is already the 24th there.
        voiceUsageService.clock = Clock.fixed(Instant.parse("2026-10-23T22:59:00Z"), VoiceUsageService.ZONE);
        jdbcTemplate.update("INSERT INTO voice_usage (owner_id, usage_date, count) VALUES (?, ?, 20)",
                owner.getOwnerId(), LocalDate.of(2026, 10, 23));
        Assertions.assertFalse(voiceUsageService.consume(owner.getOwnerId()).allowed());

        voiceUsageService.clock = Clock.fixed(Instant.parse("2026-10-23T23:00:00Z"), VoiceUsageService.ZONE);
        VoiceUsageService.Quota nextDay = voiceUsageService.consume(owner.getOwnerId());

        Assertions.assertTrue(nextDay.allowed());
        Assertions.assertEquals(1, nextDay.used());
        Assertions.assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count FROM voice_usage WHERE owner_id = ? AND usage_date = ?", Integer.class, owner.getOwnerId(), LocalDate.of(2026, 10, 24)));
    }

    @Test
    void deletingTheOwnerDeletesItsUsage() {
        OwnerEntity owner = owner(OnboardingStepEnum.DONE);
        voiceUsageService.consume(owner.getOwnerId());

        jdbcTemplate.update("DELETE FROM owner WHERE owner_id = ?", owner.getOwnerId());

        Assertions.assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM voice_usage WHERE owner_id = ?", Integer.class, owner.getOwnerId()));
    }

    private OwnerEntity owner(OnboardingStepEnum step) {
        OwnerEntity owner = new OwnerEntity();
        owner.setName("voice");
        owner.setEmail("voice-" + UUID.randomUUID() + "@test.local");
        owner.setPasswordHash("x".repeat(60));
        owner.setLanguage("pt");
        owner.setOnboardingStep(step);
        OwnerEntity saved = ownerRepository.save(owner);
        ownerIds.add(saved.getOwnerId());
        return saved;
    }

    private int usedToday(OwnerEntity owner) {
        return jdbcTemplate.queryForObject("SELECT count FROM voice_usage WHERE owner_id = ? AND usage_date = ?",
                Integer.class, owner.getOwnerId(), LocalDate.now(voiceUsageService.clock));
    }

}
