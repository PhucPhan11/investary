package com.investary.automation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import org.springframework.dao.DataIntegrityViolationException;

import com.investary.automation.application.AutomationExceptions.BroadSourceRuleException;
import com.investary.automation.application.AutomationExceptions.DuplicateSourceRuleException;
import com.investary.automation.application.AutomationExceptions.InvalidSourceRuleException;
import com.investary.automation.application.AutomationExceptions.SourceRuleNotFoundException;
import com.investary.automation.domain.EmailSourceRule;
import com.investary.automation.persistence.EmailSourceRuleRepository;
import com.investary.automation.application.SourceRuleService.SourceRuleCommand;

class SourceRuleServiceTest {

    static SourceRuleCommand command(List<String> addresses, List<String> domains, List<String> keywords, String query) {
        return new SourceRuleCommand("TCBS", addresses, domains, keywords, query, null, null, null);
    }

    @Test
    void normalisesSenders() {
        var normalized = SourceRuleService.normalize(command(Arrays.asList(" Research@TCBS.com.vn ", "", null, "research@tcbs.com.vn"),
                List.of("@TCBS.com.vn", "ssi.com.vn"), List.of(" bản tin "), "  "));
        assertThat(normalized.addresses()).containsExactly("research@tcbs.com.vn");
        assertThat(normalized.domains()).containsExactly("tcbs.com.vn", "ssi.com.vn");
        assertThat(normalized.keywords()).containsExactly("bản tin");
        assertThat(normalized.gmailQuery()).isNull();
    }

    @Test
    void reportsFieldErrors() {
        assertThatThrownBy(() -> SourceRuleService.normalize(command(List.of(), List.of(), List.of(), null)))
                .isInstanceOfSatisfying(InvalidSourceRuleException.class,
                        e -> assertThat(e.getProperties().get("errors").toString()).contains("senderAddresses"));
        assertThatThrownBy(() -> SourceRuleService.normalize(command(List.of("TCBS <a@tcbs.com.vn>"), List.of("not a domain"),
                List.of(), "in:anywhere")))
                .isInstanceOfSatisfying(InvalidSourceRuleException.class, e -> assertThat(e.getProperties().get("errors").toString())
                        .contains("senderAddresses", "senderDomains", "gmailQuery"));
    }

    private static final Instant NOW = Instant.parse("2026-11-02T03:00:00Z");
    private final EmailSourceRuleRepository rules = mock(EmailSourceRuleRepository.class);
    private final SourceRuleService service = new SourceRuleService(rules, Clock.fixed(NOW, ZoneOffset.UTC));

    private void savesWhatItIsGiven() {
        when(rules.saveAndFlush(any(EmailSourceRule.class))).thenAnswer(call -> call.getArgument(0));
        when(rules.findByNameIgnoreCase(any())).thenReturn(Optional.empty());
    }

    @Test
    void aNewRuleImportsButNeverDownloadsUnlessAsked() {
        savesWhatItIsGiven();

        var view = service.create(command(List.of("research@tcbs.com.vn"), List.of(), List.of(), null));

        assertThat(view.name()).isEqualTo("TCBS");
        assertThat(view.enabled()).isTrue();
        assertThat(view.autoImport()).isTrue();
        assertThat(view.autoPdfDownload()).isFalse();
        var explicit = service.create(new SourceRuleCommand(" SSI ", List.of(), List.of("ssi.com.vn"), List.of(), null, false, false, true));
        assertThat(explicit.name()).isEqualTo("SSI");
        assertThat(explicit.enabled()).isFalse();
        assertThat(explicit.autoImport()).isFalse();
        assertThat(explicit.autoPdfDownload()).isTrue();
    }

    @Test
    void aPublicMailboxDomainMustBeAcknowledgedOnce() {
        savesWhatItIsGiven();
        SourceRuleCommand broad = command(List.of(), List.of("gmail.com"), List.of(), null);

        assertThatThrownBy(() -> service.create(broad)).isInstanceOf(BroadSourceRuleException.class);
        verify(rules, never()).saveAndFlush(any());

        SourceRuleCommand acknowledged = new SourceRuleCommand("TCBS", List.of(), List.of("gmail.com"), List.of(), null, null, null, null, true);
        service.create(acknowledged);
        EmailSourceRule existing = new EmailSourceRule(NOW);
        existing.update("TCBS", List.of(), List.of("gmail.com"), List.of(), null, true, true, false, NOW);
        UUID id = UUID.randomUUID();
        when(rules.findById(id)).thenReturn(Optional.of(existing));
        assertThat(service.update(id, command(List.of(), List.of("gmail.com", "tcbs.com.vn"), List.of(), null)).senderDomains())
                .containsExactly("gmail.com", "tcbs.com.vn");
    }

    @Test
    void namesAreUniqueIgnoringCase() {
        savesWhatItIsGiven();
        EmailSourceRule other = mock(EmailSourceRule.class);
        when(other.getId()).thenReturn(UUID.randomUUID());
        when(rules.findByNameIgnoreCase("TCBS")).thenReturn(Optional.of(other));

        assertThatThrownBy(() -> service.create(command(List.of("research@tcbs.com.vn"), List.of(), List.of(), null)))
                .isInstanceOf(DuplicateSourceRuleException.class);

        UUID id = UUID.randomUUID();
        when(other.getId()).thenReturn(id);
        when(rules.findById(id)).thenReturn(Optional.of(other));
        when(rules.saveAndFlush(other)).thenThrow(new DataIntegrityViolationException("uq_email_source_rules_name"));
        assertThatThrownBy(() -> service.update(id, command(List.of("research@tcbs.com.vn"), List.of(), List.of(), null)))
                .as("a concurrent insert of the same name").isInstanceOf(DuplicateSourceRuleException.class);
    }

    @Test
    void unknownRulesAreNotFound() {
        UUID id = UUID.randomUUID();
        when(rules.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(id)).isInstanceOf(SourceRuleNotFoundException.class);
        assertThatThrownBy(() -> service.delete(id)).isInstanceOf(SourceRuleNotFoundException.class);
        assertThatThrownBy(() -> service.update(id, command(List.of("a@tcbs.com.vn"), List.of(), List.of(), null)))
                .isInstanceOf(SourceRuleNotFoundException.class);
    }

    @Test
    void sizeLimitsAndMalformedAddressesAreReported() {
        List<String> manyAddresses = IntStream.range(0, 51).mapToObj(i -> "r" + i + "@tcbs.com.vn").toList();
        List<String> manyDomains = IntStream.range(0, 51).mapToObj(i -> "d" + i + ".com.vn").toList();
        List<String> manyKeywords = IntStream.range(0, 21).mapToObj(i -> "từ khóa " + i).toList();
        assertThatThrownBy(() -> SourceRuleService.normalize(command(manyAddresses, manyDomains, manyKeywords, null)))
                .isInstanceOfSatisfying(InvalidSourceRuleException.class, e -> assertThat(e.getProperties().get("errors").toString())
                        .contains("at most 50 addresses", "at most 50 domains", "at most 20 keywords"));
        assertThatThrownBy(() -> SourceRuleService.normalize(command(List.of("a@tcbs.com.vn"), List.of(), List.of("x".repeat(101)), null)))
                .isInstanceOfSatisfying(InvalidSourceRuleException.class,
                        e -> assertThat(e.getProperties().get("errors").toString()).contains("at most 100 characters"));
        for (String bad : List.of("@tcbs.com.vn", "no-at-sign", "a@localhost", "a\"b@tcbs.com.vn", "a".repeat(310) + "@tcbs.com.vn")) {
            assertThatThrownBy(() -> SourceRuleService.normalize(command(List.of(bad), List.of(), List.of(), null)))
                    .as(bad).isInstanceOfSatisfying(InvalidSourceRuleException.class,
                            e -> assertThat(e.getProperties().get("errors").toString()).contains("is not a valid email address"));
        }
    }
}
