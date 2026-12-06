package com.pctheone.money_flow.services;

import com.pctheone.money_flow.entities.OwnerEntity;
import com.pctheone.money_flow.entities.PasswordResetTokenEntity;
import com.pctheone.money_flow.exceptions.PasswordResetException;
import com.pctheone.money_flow.exceptions.PasswordResetRateLimitedException;
import com.pctheone.money_flow.exceptions.WeakPasswordException;
import com.pctheone.money_flow.services.email.EmailDeliveryException;
import com.pctheone.money_flow.services.email.EmailMessage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

public class PasswordResetServiceTest {

    private static final String EMAIL = "g@example.com";
    private static final String NEW_PASSWORD = "new-password-123";

    PasswordResetTestFixture fixture;
    PasswordResetService service;
    OwnerEntity owner;

    @BeforeEach
    void setUp() {
        fixture = new PasswordResetTestFixture();
        service = fixture.service;
        owner = fixture.addOwner(7, EMAIL, "en");
    }

    //---- Request

    @Test
    void requestSendsLinkInTheOwnerLanguage() {
        service.requestReset("  G@Example.com ");

        String token = fixture.lastTokenSentTo(EMAIL);
        EmailMessage email = fixture.sentEmails().getFirst();
        Assertions.assertEquals("Money Flow: reset your password", email.subject());
        Assertions.assertTrue(email.text().startsWith("Let's set a new password, Owner."), email.text());
        Assertions.assertTrue(email.html().contains(PasswordResetTestFixture.FRONTEND_URL + "/icon-192.png"), "logo from the app");
        Assertions.assertTrue(email.text().contains(PasswordResetTestFixture.FRONTEND_URL + "/reset-password?token=" + token));
        Assertions.assertTrue(email.html().contains(PasswordResetTestFixture.FRONTEND_URL + "/reset-password?token=" + token));
        Assertions.assertTrue(email.idempotencyKey().startsWith("password-reset-"));
        Assertions.assertFalse(email.idempotencyKey().contains(token), "the raw token never leaves in the key");
    }

    @Test
    void exactEmailWinsWhenOnlyTheCaseDiffers() {
        fixture.addOwner(8, "G@example.com", "pt");

        service.requestReset("G@example.com");

        fixture.lastTokenSentTo("G@example.com");
        Assertions.assertEquals(1, fixture.sentEmails().size());
        Assertions.assertEquals(8, fixture.tokens.values().iterator().next().getOwnerId());
    }

    @Test
    void ownerWithoutLanguageGetsPortuguese() {
        owner.setLanguage(null);

        service.requestReset(EMAIL);

        fixture.lastTokenSentTo(EMAIL);
        EmailMessage email = fixture.sentEmails().getFirst();
        Assertions.assertEquals("Money Flow: redefinir sua senha", email.subject());
        Assertions.assertTrue(email.text().contains("vale por 30 minutos"), email.text());
    }

    @Test
    void onlyTheTokenHashIsStored() throws Exception {
        service.requestReset(EMAIL);

        String token = fixture.lastTokenSentTo(EMAIL);
        Assertions.assertEquals(32, Base64.getUrlDecoder().decode(token).length);
        Assertions.assertFalse(token.contains("="), "no padding");

        Assertions.assertEquals(1, fixture.tokens.size());
        PasswordResetTokenEntity stored = fixture.tokens.values().iterator().next();
        String expectedHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        Assertions.assertNotEquals(token, stored.getTokenHash());
        Assertions.assertEquals(expectedHash, stored.getTokenHash());
        Assertions.assertEquals(64, stored.getTokenHash().length());
        Assertions.assertEquals(owner.getOwnerId(), stored.getOwnerId());
        Assertions.assertNull(stored.getUsedAt());
        Assertions.assertEquals(stored.getCreatedAt().plusMinutes(30), stored.getExpiresAt());
    }

    @Test
    void unknownEmailSendsNothing() {
        Assertions.assertDoesNotThrow(() -> service.requestReset("nobody@example.com"));

        Mockito.verifyNoInteractions(fixture.emailSender);
        Assertions.assertTrue(fixture.tokens.isEmpty());
    }

    @Test
    void failureWhileSendingNeverReachesTheCaller() {
        Mockito.when(fixture.ownerRepository.findAllByEmailIgnoreCase(ArgumentMatchers.anyString())).thenThrow(new RuntimeException("db down"));

        Assertions.assertDoesNotThrow(() -> service.requestReset(EMAIL));
    }

    @Test
    void emailProviderFailureNeverReachesTheCaller() {
        Mockito.doThrow(new EmailDeliveryException("HTTP 502")).when(fixture.emailSender).send(ArgumentMatchers.any());

        Assertions.assertDoesNotThrow(() -> service.requestReset(EMAIL));
    }

    @Test
    void firstNameIsCapitalized() {
        owner.setName("guilherme silva");
        owner.setLanguage("pt");

        service.requestReset(EMAIL);

        EmailMessage email = fixture.sentEmails().getFirst();
        Assertions.assertTrue(email.text().startsWith("Vamos criar uma senha nova, Guilherme."), email.text());
    }

    @Test
    void ownerNameIsEscapedInTheHtml() {
        owner.setName("<b>Eve</b>");

        service.requestReset(EMAIL);

        EmailMessage email = fixture.sentEmails().getFirst();
        Assertions.assertFalse(email.html().contains("<b>Eve"), email.html());
        Assertions.assertTrue(email.html().contains("&lt;b&gt;Eve"), email.html());
    }

    @Test
    void fourthRequestWithinAnHourIsRateLimitedEvenForUnknownEmails() {
        for (String email : new String[]{EMAIL, "nobody@example.com"}) {
            for (int i = 0; i < 3; i++)
                service.requestReset(email);
            Assertions.assertThrows(PasswordResetRateLimitedException.class, () -> service.requestReset(email.toUpperCase()));
        }
    }

    //---- Confirm

    @Test
    void confirmChangesPasswordEndsSessionsAndNotifies() {
        service.requestReset(EMAIL);
        String token = fixture.lastTokenSentTo(EMAIL);
        fixture.clock.advance(Duration.ofMinutes(5).plusMillis(400));

        service.confirmReset(token, NEW_PASSWORD);

        LocalDateTime now = LocalDateTime.now(fixture.clock);
        Assertions.assertTrue(fixture.passwordEncoder.matches(NEW_PASSWORD, owner.getPasswordHash()));
        Assertions.assertEquals(now.truncatedTo(ChronoUnit.SECONDS), owner.getPasswordChangedAt());
        Assertions.assertEquals(now, fixture.tokens.values().iterator().next().getUsedAt());
        EmailMessage notice = fixture.sentEmails().getLast();
        Assertions.assertEquals(EMAIL, notice.to());
        Assertions.assertEquals("Money Flow: your password was changed", notice.subject());
        Assertions.assertTrue(notice.text().contains(PasswordResetTestFixture.SUPPORT_EMAIL));
        Mockito.verify(fixture.refreshTokenService).revokeAllSessions(owner.getOwnerId());
    }

    @Test
    void alreadyUsedTokenIsRejected() {
        service.requestReset(EMAIL);
        String token = fixture.lastTokenSentTo(EMAIL);
        service.confirmReset(token, NEW_PASSWORD);

        assertRejected(PasswordResetException.Reason.TOKEN_USED, token, "another-password-1");
        Assertions.assertTrue(fixture.passwordEncoder.matches(NEW_PASSWORD, owner.getPasswordHash()));
    }

    @Test
    void expiredTokenIsRejected() {
        service.requestReset(EMAIL);
        String token = fixture.lastTokenSentTo(EMAIL);
        fixture.clock.advance(Duration.ofMinutes(30).plusSeconds(1));

        assertRejected(PasswordResetException.Reason.TOKEN_EXPIRED, token, NEW_PASSWORD);
        Assertions.assertTrue(fixture.passwordEncoder.matches("old-password", owner.getPasswordHash()));
        Assertions.assertNull(owner.getPasswordChangedAt());
    }

    @Test
    void tokenStillValidAtThirtyMinutes() {
        service.requestReset(EMAIL);
        String token = fixture.lastTokenSentTo(EMAIL);
        fixture.clock.advance(Duration.ofMinutes(30));

        Assertions.assertDoesNotThrow(() -> service.confirmReset(token, NEW_PASSWORD));
    }

    @Test
    void replacedTokenIsRejectedAndTheNewOneWorks() {
        service.requestReset(EMAIL);
        String first = fixture.lastTokenSentTo(EMAIL);
        service.requestReset(EMAIL);
        String second = fixture.lastTokenSentTo(EMAIL);
        Assertions.assertNotEquals(first, second);
        Assertions.assertEquals(1, fixture.tokens.size());

        assertRejected(PasswordResetException.Reason.TOKEN_INVALID, first, NEW_PASSWORD);
        Assertions.assertDoesNotThrow(() -> service.confirmReset(second, NEW_PASSWORD));
    }

    @Test
    void unknownOrMissingTokenIsInvalid() {
        assertRejected(PasswordResetException.Reason.TOKEN_INVALID, "not-a-token", NEW_PASSWORD);
        assertRejected(PasswordResetException.Reason.TOKEN_INVALID, null, NEW_PASSWORD);
        assertRejected(PasswordResetException.Reason.TOKEN_INVALID, " ", NEW_PASSWORD);
    }

    @Test
    void weakPasswordIsRejectedWithoutConsumingTheToken() {
        service.requestReset(EMAIL);
        String token = fixture.lastTokenSentTo(EMAIL);

        for (String weak : new String[]{null, "", "        ", "short1", "ç".repeat(37)})
            Assertions.assertThrows(WeakPasswordException.class, () -> service.confirmReset(token, weak), String.valueOf(weak));

        Assertions.assertNull(fixture.tokens.values().iterator().next().getUsedAt());
        Assertions.assertNull(owner.getPasswordChangedAt());
        Mockito.verify(fixture.ownerRepository, Mockito.never()).save(ArgumentMatchers.any());
        Mockito.verifyNoInteractions(fixture.refreshTokenService);
        Assertions.assertDoesNotThrow(() -> service.confirmReset(token, NEW_PASSWORD));
    }

    //---- Sessions

    @Test
    void sessionsIssuedBeforeTheResetAreRevoked() {
        AuthService authService = new AuthService(fixture.passwordEncoder, fixture.ownerRepository);
        authService.jwtSecret = "tmpGFRC21ovxZhKhbd11YOC3Kw8YDyg5KcBb1dlMY0c=";
        authService.jwtExpiration = 3600000L;
        authService.clock = fixture.clock;
        String oldSession = authService.generateToken(owner.getOwnerId());
        Assertions.assertEquals(Optional.of(owner.getOwnerId()), authService.validateToken(oldSession));

        service.requestReset(EMAIL);
        String token = fixture.lastTokenSentTo(EMAIL);
        fixture.clock.advance(Duration.ofSeconds(2));
        service.confirmReset(token, NEW_PASSWORD);
        //---- Login right after the reset, in the same second.
        String newSession = authService.generateToken(owner.getOwnerId());

        Assertions.assertEquals(Optional.empty(), authService.validateToken(oldSession));
        Assertions.assertEquals(Optional.of(owner.getOwnerId()), authService.validateToken(newSession));
        Assertions.assertEquals(Optional.of(owner.getOwnerId()), authService.authenticate(EMAIL, NEW_PASSWORD));
    }

    private void assertRejected(PasswordResetException.Reason reason, String token, String password) {
        PasswordResetException e = Assertions.assertThrows(PasswordResetException.class, () -> service.confirmReset(token, password));
        Assertions.assertEquals(reason, e.getReason());
    }
}
