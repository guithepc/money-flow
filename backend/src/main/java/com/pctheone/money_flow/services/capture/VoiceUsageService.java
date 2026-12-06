package com.pctheone.money_flow.services.capture;

import com.pctheone.money_flow.enums.LanguageEnum;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

//---- Daily caps per owner on messages that cost OpenAI calls.
//---- Voice (#27): a Whisper transcription plus a GPT parse, checked before the audio is transcribed.
//---- Text: a GPT parse of a typed sentence. Separate and higher cap, so typing stays the
//---- fallback when the voice cap is reached.
@Service
public class VoiceUsageService {

    private static final Logger log = LoggerFactory.getLogger(VoiceUsageService.class);

    //---- Same zone as the server; revisit when there is a per-user timezone.
    static final ZoneId ZONE = ZoneId.of("Europe/Lisbon");

    @Value("${voice.daily-limit:20}")
    int dailyLimit;

    @Value("${text.daily-limit:100}")
    int textDailyLimit;

    //---- Guardrails P0: an account younger than a day gets lower caps, so throwaway accounts are not worth creating
    //---- to multiply the quota. Real new users still have room to try the app.
    @Value("${voice.new-account-daily-limit:5}")
    int newAccountDailyLimit;

    @Value("${text.new-account-daily-limit:20}")
    int newAccountTextDailyLimit;

    static final java.time.Duration NEW_ACCOUNT_AGE = java.time.Duration.ofHours(24);

    @Autowired
    JdbcTemplate jdbcTemplate;

    Clock clock = Clock.system(ZONE);

    //---- used includes the message being checked. Over the limit, nothing that costs money may run.
    public record Quota(int used, int limit) {

        public boolean allowed() {
            return used <= limit;
        }

        public int remaining() {
            return Math.max(0, limit - used);
        }
    }

    //---- Counts the voice message (atomic upsert, also over the limit) and tells whether it may be transcribed.
    public Quota consume(Integer ownerId) {
        Integer used = jdbcTemplate.queryForObject("""
                INSERT INTO voice_usage (owner_id, usage_date, count) VALUES (?, ?, 1)
                ON CONFLICT (owner_id, usage_date) DO UPDATE SET count = voice_usage.count + 1
                RETURNING count
                """, Integer.class, ownerId, LocalDate.now(clock));
        Quota quota = new Quota(used == null ? 0 : used, isNewAccount(ownerId) ? Math.min(newAccountDailyLimit, dailyLimit) : dailyLimit);
        if (!quota.allowed())
            log.info("Owner {} is over the daily voice limit ({}/{}), voice message skipped before transcription.",
                    ownerId, quota.used(), quota.limit());
        return quota;
    }

    //---- Same as consume, for typed messages parsed by GPT.
    public Quota consumeText(Integer ownerId) {
        Integer used = jdbcTemplate.queryForObject("""
                INSERT INTO voice_usage (owner_id, usage_date, text_count) VALUES (?, ?, 1)
                ON CONFLICT (owner_id, usage_date) DO UPDATE SET text_count = voice_usage.text_count + 1
                RETURNING text_count
                """, Integer.class, ownerId, LocalDate.now(clock));
        Quota quota = new Quota(used == null ? 0 : used, isNewAccount(ownerId) ? Math.min(newAccountTextDailyLimit, textDailyLimit) : textDailyLimit);
        if (!quota.allowed())
            log.info("Owner {} is over the daily text limit ({}/{}), text message skipped before parsing.",
                    ownerId, quota.used(), quota.limit());
        return quota;
    }

    //---- owner.created_at (V11) is not mapped in OwnerEntity, so it is read here directly.
    boolean isNewAccount(Integer ownerId) {
        //---- Compared in SQL: created_at is a TIMESTAMP filled by the database's own now().
        Boolean recent = jdbcTemplate.query("SELECT created_at > now() - make_interval(hours => ?) FROM owner WHERE owner_id = ?",
                rs -> rs.next() ? rs.getBoolean(1) : Boolean.FALSE, (int) NEW_ACCOUNT_AGE.toHours(), ownerId);
        return Boolean.TRUE.equals(recent);
    }
}
