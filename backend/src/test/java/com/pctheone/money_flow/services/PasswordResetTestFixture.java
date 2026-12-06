package com.pctheone.money_flow.services;

import com.pctheone.money_flow.entities.OwnerEntity;
import com.pctheone.money_flow.entities.PasswordResetTokenEntity;
import com.pctheone.money_flow.enums.OnboardingStepEnum;
import com.pctheone.money_flow.repositories.OwnerRepository;
import com.pctheone.money_flow.repositories.PasswordResetTokenRepository;
import com.pctheone.money_flow.services.email.EmailMessage;
import com.pctheone.money_flow.services.email.EmailSender;
import com.pctheone.money_flow.utils.MutableClock;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

//---- PasswordResetService wired without a database: repositories backed by in-memory maps, a controllable
//---- clock and a direct executor, so the "async" part runs before requestReset returns.
public class PasswordResetTestFixture {

    public static final String FRONTEND_URL = "https://moneyflow.test";
    public static final String SUPPORT_EMAIL = "support@moneyflow.test";

    //---- Starts at the real time: JWTs built with this clock are still checked for expiry against the real time.
    public final MutableClock clock = new MutableClock(Instant.now().truncatedTo(ChronoUnit.SECONDS));
    public final OwnerRepository ownerRepository = Mockito.mock(OwnerRepository.class);
    public final PasswordResetTokenRepository tokenRepository = Mockito.mock(PasswordResetTokenRepository.class);
    public final EmailSender emailSender = Mockito.mock(EmailSender.class);
    public final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    public final PasswordResetRateLimiter rateLimiter = new PasswordResetRateLimiter();
    public final RefreshTokenService refreshTokenService = Mockito.mock(RefreshTokenService.class);
    public final PasswordResetService service = new PasswordResetService();

    //---- token_hash -> row, i.e. the password_reset_token table.
    public final Map<String, PasswordResetTokenEntity> tokens = new ConcurrentHashMap<>();
    public final List<OwnerEntity> owners = new ArrayList<>();
    private final AtomicInteger nextTokenId = new AtomicInteger(1);

    public PasswordResetTestFixture() {
        rateLimiter.clock = clock;

        service.frontendUrl = FRONTEND_URL;
        service.supportEmail = SUPPORT_EMAIL;
        service.ownerRepository = ownerRepository;
        service.tokenRepository = tokenRepository;
        service.rateLimiter = rateLimiter;
        service.passwordEncoder = passwordEncoder;
        service.emailSender = emailSender;
        service.refreshTokenService = refreshTokenService;
        service.clock = clock;
        service.transactionTemplate = new TransactionTemplate(Mockito.mock(PlatformTransactionManager.class));
        service.executor = Runnable::run;

        Mockito.when(tokenRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> store(invocation.getArgument(0)));
        Mockito.when(tokenRepository.saveAndFlush(ArgumentMatchers.any())).thenAnswer(invocation -> store(invocation.getArgument(0)));
        Mockito.when(tokenRepository.findByTokenHashForUpdate(ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(tokens.get(invocation.<String>getArgument(0))));
        Mockito.when(tokenRepository.deleteUnusedByOwnerId(ArgumentMatchers.anyInt())).thenAnswer(invocation -> {
            Integer ownerId = invocation.getArgument(0);
            int before = tokens.size();
            tokens.values().removeIf(token -> token.getOwnerId().equals(ownerId) && token.getUsedAt() == null);
            return before - tokens.size();
        });

        Mockito.when(ownerRepository.findAllByEmailIgnoreCase(ArgumentMatchers.anyString())).thenAnswer(invocation -> {
            String email = invocation.getArgument(0);
            return owners.stream().filter(owner -> owner.getEmail().equalsIgnoreCase(email)).toList();
        });
        Mockito.when(ownerRepository.findByEmail(ArgumentMatchers.anyString())).thenAnswer(invocation ->
                owners.stream().filter(owner -> owner.getEmail().equals(invocation.getArgument(0))).findFirst());
        Mockito.when(ownerRepository.findByIdForUpdate(ArgumentMatchers.anyInt())).thenAnswer(invocation -> findOwner(invocation.getArgument(0)));
        Mockito.when(ownerRepository.findById(ArgumentMatchers.anyInt())).thenAnswer(invocation -> findOwner(invocation.getArgument(0)));
        Mockito.when(ownerRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    public OwnerEntity addOwner(int ownerId, String email, String language) {
        OwnerEntity owner = new OwnerEntity();
        owner.setOwnerId(ownerId);
        owner.setName("Owner " + ownerId);
        owner.setEmail(email);
        owner.setLanguage(language);
        owner.setPasswordHash(passwordEncoder.encode("old-password"));
        owner.setOnboardingStep(OnboardingStepEnum.DONE);
        owners.add(owner);
        return owner;
    }

    //---- Every email sent so far, oldest first.
    public List<EmailMessage> sentEmails() {
        ArgumentCaptor<EmailMessage> emails = ArgumentCaptor.forClass(EmailMessage.class);
        Mockito.verify(emailSender, Mockito.atLeast(0)).send(emails.capture());
        return emails.getAllValues();
    }

    //---- Raw token from the last reset link emailed to this address.
    public String lastTokenSentTo(String email) {
        String marker = "/reset-password?token=";
        String text = sentEmails().reversed().stream()
                .filter(message -> message.to().equals(email) && message.text().contains(marker))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No reset link sent to " + email))
                .text();
        String token = text.substring(text.indexOf(marker) + marker.length());
        return token.split("\\s")[0];
    }

    private Optional<OwnerEntity> findOwner(Integer ownerId) {
        return owners.stream().filter(owner -> owner.getOwnerId().equals(ownerId)).findFirst();
    }

    private PasswordResetTokenEntity store(PasswordResetTokenEntity token) {
        if (token.getId() == null)
            token.setId(nextTokenId.getAndIncrement());
        tokens.put(token.getTokenHash(), token);
        return token;
    }
}
