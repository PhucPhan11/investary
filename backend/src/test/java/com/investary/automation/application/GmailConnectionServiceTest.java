package com.investary.automation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.investary.automation.GmailProperties;
import com.investary.automation.application.AutomationExceptions.GmailNotConfiguredException;
import com.investary.automation.domain.GmailAccountStatus;
import com.investary.automation.google.GmailApiClient;
import com.investary.automation.google.GmailApiClient.Profile;
import com.investary.automation.google.GoogleExceptions.GoogleApiException;
import com.investary.automation.google.GoogleOAuthClient;
import com.investary.automation.google.GoogleOAuthClient.Tokens;
import com.investary.automation.persistence.GmailAccountStore;
import com.investary.automation.persistence.GmailAccountStore.AccountRow;
import com.investary.automation.security.OAuthStateStore;
import com.investary.automation.security.OAuthStateStore.Authorization;
import com.investary.automation.security.TokenCipher;
import com.investary.automation.security.TokenCipher.TokenUnreadableException;

/**
 * The OAuth callback: every failure ends in a fixed reason code, and no token is stored unless the read-only
 * scope, a refresh token and a readable profile were all granted. Synthetic values only.
 */
class GmailConnectionServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-02T03:00:00Z");
    private static final String EMAIL = "research@example.invalid";

    private final GmailProperties properties = mock(GmailProperties.class);
    private final OAuthStateStore states = mock(OAuthStateStore.class);
    private final GoogleOAuthClient oauth = mock(GoogleOAuthClient.class);
    private final GmailApiClient gmail = mock(GmailApiClient.class);
    private final TokenCipher cipher = mock(TokenCipher.class);
    private final GmailAccountStore accounts = mock(GmailAccountStore.class);
    private final GmailAccessTokens tokens = mock(GmailAccessTokens.class);
    private final GmailConnectionService service = new GmailConnectionService(properties, states, oauth, gmail, cipher, accounts, tokens,
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final Tokens granted = new Tokens("access-1", 3600, "refresh-1", "openid " + GmailProperties.SCOPE);

    @BeforeEach
    void setUp() {
        when(properties.credentialsConfigured()).thenReturn(true);
        when(cipher.isAvailable()).thenReturn(true);
        when(cipher.keyId()).thenReturn("k1");
        when(cipher.encrypt(anyString(), any())).thenReturn(new byte[] {1, 2, 3});
        when(states.consume("state-1", "binding-1")).thenReturn(Optional.of("verifier-1"));
        when(oauth.exchangeCode("code-1", "verifier-1")).thenReturn(granted);
        when(gmail.profile(any())).thenReturn(new Profile(EMAIL, "100"));
        when(accounts.findActive()).thenReturn(Optional.empty());
        when(accounts.findByEmail(EMAIL)).thenReturn(Optional.empty());
    }

    @Test
    void connectNeedsCredentialsAndATokenKey() {
        when(cipher.isAvailable()).thenReturn(false);
        assertThatThrownBy(service::connect).isInstanceOf(GmailNotConfiguredException.class);
        assertThat(service.complete("code-1", "state-1", null, "binding-1")).contains("NOT_CONFIGURED");
        verifyNoInteractions(states);
    }

    @Test
    void connectReturnsTheConsentUrlAndTheBrowserBinding() {
        when(states.start()).thenReturn(new Authorization("state-1", "binding-1", "verifier-1", "challenge-1"));
        when(oauth.authorizationUrl("state-1", "challenge-1")).thenReturn("https://accounts.example.invalid/consent");

        GmailConnectionService.PendingAuthorization pending = service.connect();

        assertThat(pending.authorizationUrl()).isEqualTo("https://accounts.example.invalid/consent");
        assertThat(pending.browserBinding()).isEqualTo("binding-1");
        assertThat(pending.toString()).doesNotContain("binding-1");
    }

    @Test
    void aGoogleErrorStillConsumesTheState() {
        assertThat(service.complete(null, "state-1", "access_denied", "binding-1")).contains("ACCESS_DENIED");
        assertThat(service.complete(null, "state-1", "server_error", "binding-1")).contains("GOOGLE_ERROR");
        verify(states, org.mockito.Mockito.times(2)).consume("state-1", "binding-1");
        verifyNoInteractions(oauth);
    }

    @Test
    void anUnknownStateOrAMissingCodeIsRejectedBeforeAnyExchange() {
        assertThat(service.complete("code-1", "forged", " ", "binding-1")).contains("INVALID_STATE");
        assertThat(service.complete(" ", "state-1", null, "binding-1")).contains("GOOGLE_ERROR");
        assertThat(service.complete(null, "state-1", null, "binding-1")).contains("GOOGLE_ERROR");
        assertThat(service.complete("x".repeat(2049), "state-1", null, "binding-1")).contains("GOOGLE_ERROR");
        verify(oauth, never()).exchangeCode(anyString(), anyString());
    }

    @Test
    void aFailedExchangeStoresNothing() {
        when(oauth.exchangeCode("code-1", "verifier-1")).thenThrow(new GoogleApiException("invalid_grant", "bad code"));

        assertThat(service.complete("code-1", "state-1", null, "binding-1")).contains("TOKEN_EXCHANGE_FAILED");
        verifyNoInteractions(accounts, tokens);
    }

    @Test
    void withoutTheReadOnlyScopeTheGrantIsRevoked() {
        when(oauth.exchangeCode("code-1", "verifier-1")).thenReturn(new Tokens("access-1", 3600, "refresh-1", "openid email"));

        assertThat(service.complete("code-1", "state-1", null, "binding-1")).contains("SCOPE_NOT_GRANTED");
        verify(oauth).revoke("access-1");
        verifyNoInteractions(accounts, tokens);
    }

    @Test
    void withoutARefreshTokenNothingIsStored() {
        when(oauth.exchangeCode("code-1", "verifier-1")).thenReturn(new Tokens("access-1", 3600, " ", GmailProperties.SCOPE));
        assertThat(service.complete("code-1", "state-1", null, "binding-1")).contains("NO_REFRESH_TOKEN");
        when(oauth.exchangeCode("code-1", "verifier-1")).thenReturn(new Tokens("access-1", 3600, null, GmailProperties.SCOPE));
        assertThat(service.complete("code-1", "state-1", null, "binding-1")).contains("NO_REFRESH_TOKEN");
        verifyNoInteractions(accounts, tokens);
    }

    @Test
    void anUnreadableProfileIsAGoogleError() {
        when(gmail.profile(any())).thenThrow(new GoogleApiException("unavailable", "down"));
        assertThat(service.complete("code-1", "state-1", null, "binding-1")).contains("GOOGLE_ERROR");

        org.mockito.Mockito.doReturn(new Profile(" ", "100")).when(gmail).profile(any());
        assertThat(service.complete("code-1", "state-1", null, "binding-1")).contains("GOOGLE_ERROR");
        org.mockito.Mockito.doReturn(new Profile(null, "100")).when(gmail).profile(any());
        assertThat(service.complete("code-1", "state-1", null, "binding-1")).contains("GOOGLE_ERROR");
        org.mockito.Mockito.doReturn(new Profile("a".repeat(310) + "@example.invalid", "100")).when(gmail).profile(any());
        assertThat(service.complete("code-1", "state-1", null, "binding-1")).contains("GOOGLE_ERROR");
        verifyNoInteractions(tokens);
    }

    @Test
    void onlyOneGmailAccountCanBeConnected() {
        when(accounts.findActive()).thenReturn(Optional.of(account(UUID.randomUUID(), "other@example.invalid", new byte[] {9})));

        assertThat(service.complete("code-1", "state-1", null, "binding-1")).contains("ACCOUNT_LIMIT");
        verify(oauth).revoke("refresh-1");
        verify(accounts, never()).insertConnected(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aNewAccountIsStoredWithAnEncryptedRefreshToken() {
        assertThat(service.complete("code-1", "state-1", null, "binding-1")).isEmpty();

        verify(accounts).insertConnected(any(UUID.class), eq(EMAIL), eq(new byte[] {1, 2, 3}), eq("k1"), eq(granted.scope()), eq(NOW));
        verify(tokens).put(any(UUID.class), eq(granted));
    }

    @Test
    void reconnectingTheSameAccountUpdatesItInPlace() {
        UUID id = UUID.randomUUID();
        AccountRow existing = account(id, EMAIL.toUpperCase(), new byte[] {9});
        when(accounts.findActive()).thenReturn(Optional.of(existing));
        when(accounts.findByEmail(EMAIL)).thenReturn(Optional.of(existing));

        assertThat(service.complete("code-1", "state-1", null, "binding-1")).isEmpty();

        verify(cipher).encrypt("refresh-1", id);
        verify(accounts).updateConnected(id, new byte[] {1, 2, 3}, "k1", granted.scope(), NOW);
        verify(tokens).put(id, granted);
    }

    @Test
    void disconnectRevokesTheGrantWhenTheTokenIsReadable() {
        UUID id = UUID.randomUUID();
        when(accounts.findActive()).thenReturn(Optional.of(account(id, EMAIL, new byte[] {9})));
        when(cipher.decrypt(new byte[] {9}, "k1", id)).thenReturn("refresh-1");

        service.disconnect();

        verify(oauth).revoke("refresh-1");
        verify(tokens).evict(id);
        verify(accounts).disconnect(id, NOW);
    }

    @Test
    void disconnectForgetsTheAccountEvenWhenTheTokenCannotBeRevoked() {
        UUID id = UUID.randomUUID();
        when(accounts.findActive()).thenReturn(Optional.of(account(id, EMAIL, new byte[] {9})));
        when(cipher.decrypt(any(), any(), any())).thenThrow(new TokenUnreadableException());
        service.disconnect();
        verify(accounts).disconnect(id, NOW);

        UUID noToken = UUID.randomUUID();
        when(accounts.findActive()).thenReturn(Optional.of(account(noToken, EMAIL, null)));
        service.disconnect();
        verify(accounts).disconnect(noToken, NOW);

        UUID noKey = UUID.randomUUID();
        when(cipher.isAvailable()).thenReturn(false);
        when(accounts.findActive()).thenReturn(Optional.of(account(noKey, EMAIL, new byte[] {9})));
        service.disconnect();
        verify(accounts).disconnect(noKey, NOW);
        verify(oauth, never()).revoke(anyString());
    }

    @Test
    void disconnectWithoutAnAccountDoesNothing() {
        service.disconnect();

        verify(accounts, never()).disconnect(any(), any());
        verifyNoInteractions(tokens);
    }

    private static AccountRow account(UUID id, String email, byte[] ciphertext) {
        return new AccountRow(id, email, GmailAccountStatus.CONNECTED, ciphertext, "k1", GmailProperties.SCOPE, NOW, null, null, null, null,
                null, null, null, null, null);
    }
}
