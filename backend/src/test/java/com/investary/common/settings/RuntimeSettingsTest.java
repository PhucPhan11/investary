package com.investary.common.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;

import com.investary.common.settings.SettingsExceptions.InvalidSettingsException;
import com.investary.common.settings.SettingsExceptions.SettingsConflictException;
import com.investary.common.settings.SettingsExceptions.UnknownSettingsSectionException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

/** Overrides, validation per field type, conflicts and caching of {@link RuntimeSettings}, over a mocked store. */
class RuntimeSettingsTest {

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final SettingsStore store = mock(SettingsStore.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final List<String> crossFieldErrors = new java.util.ArrayList<>();
    private RuntimeSettings settings;

    @BeforeEach
    void setUp() {
        SettingsContributor processing = new SettingsContributor() {
            @Override
            public List<SettingField> fields() {
                return List.of(
                        SettingField.bool("processing", "enabled", 0, "Enabled", null, () -> true),
                        SettingField.integer("processing", "dailyCap", 1, "Daily cap", null, () -> 10, 1, 50),
                        SettingField.of("processing", "runAt", SettingType.TIME, 2, "Run at", null, () -> "07:30"),
                        SettingField.of("processing", "zone", SettingType.ZONE, 3, "Zone", null, () -> "Asia/Ho_Chi_Minh"),
                        SettingField.of("processing", "portfolio", SettingType.UUID, 4, "Portfolio", null, null).withNullable(),
                        SettingField.of("processing", "mode", SettingType.ENUM, 5, "Mode", null, () -> "AUTO").withOptions(List.of("AUTO", "SKIP")),
                        SettingField.of("processing", "label", SettingType.TEXT, 6, "Label", null, () -> ""),
                        SettingField.bool("processing", "fixed", 7, "Fixed", null, () -> false).withReadOnly());
            }

            @Override
            public void validate(String section, Map<String, Object> values, Map<String, String> errors) {
                crossFieldErrors.forEach(message -> errors.put("dailyCap", message));
            }
        };
        SettingsContributor others = () -> List.of(
                SettingField.bool("custom", "flag", 0, "Flag", null, () -> false),
                SettingField.bool("gmail", "sync", 0, "Sync", null, () -> true),
                SettingField.bool("ai", "chat", 0, "Chat", null, () -> true),
                SettingField.bool("brief", "daily", 0, "Daily", null, () -> true));
        @SuppressWarnings("unchecked")
        ObjectProvider<SettingsContributor> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(invocation -> Stream.of(processing, others));
        settings = new RuntimeSettings(store, provider, events, json);
        when(store.find(anyString())).thenReturn(Optional.empty());
        when(store.write(anyString(), anyString(), anyInt())).thenReturn(Optional.of(1));
    }

    @Test
    void typedReadsReturnOnlyValuesOfTheRightType() {
        stored("processing", """
                {"enabled": false, "dailyCap": 7, "runAt": "06:00", "portfolio": "not-a-uuid", "label": null, "mode": 3}""");

        assertThat(settings.bool("processing", "enabled")).contains(false);
        assertThat(settings.bool("processing", "dailyCap")).isEmpty();
        assertThat(settings.integer("processing", "dailyCap", 10)).isEqualTo(7);
        assertThat(settings.integer("processing", "missing", 10)).isEqualTo(10);
        assertThat(settings.text("processing", "runAt")).contains("06:00");
        assertThat(settings.text("processing", "mode")).as("a number is not text").isEmpty();
        assertThat(settings.text("processing", "label")).as("null means no override").isEmpty();
        assertThat(settings.uuid("processing", "portfolio")).as("invalid id").isEmpty();
        assertThat(settings.bool("processing", "missing", true)).isTrue();
    }

    @Test
    void aStoredValueThatIsNotAnObjectIsIgnored() {
        stored("processing", "[1, 2]");

        assertThat(settings.bool("processing", "enabled")).isEmpty();
        assertThat(settings.section("processing").version()).isEqualTo(3);
    }

    @Test
    void sectionsAreOrderedAndShowDefaultsAndOverrides() {
        stored("processing", """
                {"dailyCap": 20, "portfolio": "%s"}""".formatted(UUID.randomUUID()));

        assertThat(settings.sections()).extracting(RuntimeSettings.SectionView::section)
                .containsExactly("gmail", "processing", "brief", "ai", "custom");
        var section = settings.section("processing");
        assertThat(field(section, "dailyCap").value()).isEqualTo(20L);
        assertThat(field(section, "dailyCap").overridden()).isTrue();
        assertThat(field(section, "dailyCap").defaultValue()).isEqualTo(10);
        assertThat(field(section, "enabled").value()).isEqualTo(true);
        assertThat(field(section, "enabled").overridden()).isFalse();
        assertThat(field(section, "portfolio").defaultValue()).isNull();
        assertThat(settings.uuid("processing", "portfolio")).isPresent();
        assertThatThrownBy(() -> settings.section("nope")).isInstanceOf(UnknownSettingsSectionException.class);
    }

    @Test
    void validValuesAreSavedNormalisedAndPublished() {
        Map<String, JsonNode> values = new LinkedHashMap<>();
        values.put("enabled", NODES.booleanNode(false));
        values.put("dailyCap", NODES.numberNode(50));
        values.put("runAt", NODES.stringNode("7:05"));
        values.put("zone", NODES.stringNode("UTC"));
        values.put("portfolio", NODES.stringNode(UUID.randomUUID().toString()));
        values.put("mode", NODES.stringNode("SKIP"));
        values.put("label", NODES.stringNode(""));

        settings.update("processing", 0, values);

        ArgumentCaptor<String> written = ArgumentCaptor.forClass(String.class);
        verify(store).write(eq("processing"), written.capture(), eq(0));
        JsonNode saved = json.readTree(written.getValue());
        assertThat(saved.get("runAt").asString()).as("time normalised to HH:mm").isEqualTo("07:05");
        assertThat(saved.get("dailyCap").intValue()).isEqualTo(50);
        assertThat(saved.get("label").asString()).as("blank text is a value, not a reset").isEmpty();
        verify(events).publishEvent(new SettingsChangedEvent("processing"));
    }

    @Test
    void nullAndBlankValuesRemoveOverrides() {
        stored("processing", """
                {"dailyCap": 20, "mode": "SKIP"}""");
        Map<String, JsonNode> values = new LinkedHashMap<>();
        values.put("dailyCap", NODES.nullNode());
        values.put("mode", NODES.stringNode("  "));

        settings.update("processing", 3, values);

        ArgumentCaptor<String> written = ArgumentCaptor.forClass(String.class);
        verify(store).write(eq("processing"), written.capture(), eq(3));
        assertThat(json.readTree(written.getValue()).isEmpty()).isTrue();
    }

    @Test
    void everyInvalidFieldIsReportedAndNothingIsWritten() {
        Map<String, JsonNode> values = new LinkedHashMap<>();
        values.put("enabled", NODES.stringNode("yes"));
        values.put("dailyCap", NODES.numberNode(51));
        values.put("runAt", NODES.stringNode("24:00"));
        values.put("zone", NODES.stringNode("GMT+7"));
        values.put("portfolio", NODES.stringNode("abc"));
        values.put("mode", NODES.stringNode("FAST"));
        values.put("label", NODES.stringNode("x".repeat(201)));
        values.put("fixed", NODES.booleanNode(true));
        values.put("unknown", NODES.booleanNode(true));

        assertThatThrownBy(() -> settings.update("processing", 0, values))
                .isInstanceOfSatisfying(InvalidSettingsException.class, e -> assertThat(errors(e)).containsOnly(
                        Map.entry("enabled", "must be true or false"),
                        Map.entry("dailyCap", "must be between 1 and 50"),
                        Map.entry("runAt", "must be a time HH:mm"),
                        Map.entry("zone", "must be an IANA time zone such as Asia/Ho_Chi_Minh"),
                        Map.entry("portfolio", "must be an id"),
                        Map.entry("mode", "must be one of AUTO, SKIP"),
                        Map.entry("label", "must be text"),
                        Map.entry("fixed", "can only be changed in the configuration"),
                        Map.entry("unknown", "is not a setting of section processing")));
        verify(store, never()).write(anyString(), anyString(), anyInt());
        verify(events, never()).publishEvent(any());
    }

    @Test
    void wrongJsonTypesAreRejected() {
        Map<String, JsonNode> values = new LinkedHashMap<>();
        values.put("dailyCap", NODES.stringNode("5"));
        values.put("zone", NODES.numberNode(7));
        values.put("portfolio", NODES.numberNode(1));
        values.put("runAt", NODES.numberNode(7));

        assertThatThrownBy(() -> settings.update("processing", 0, values))
                .isInstanceOfSatisfying(InvalidSettingsException.class, e -> assertThat(errors(e)).containsOnly(
                        Map.entry("dailyCap", "must be a whole number"),
                        Map.entry("zone", "must be an IANA time zone"),
                        Map.entry("portfolio", "must be an id"),
                        Map.entry("runAt", "must be a time HH:mm")));

        assertThatThrownBy(() -> settings.update("processing", 0, Map.of("zone", NODES.stringNode("Mars/Olympus"))))
                .isInstanceOfSatisfying(InvalidSettingsException.class,
                        e -> assertThat(errors(e)).containsEntry("zone", "is not a known IANA time zone"));
        assertThatThrownBy(() -> settings.update("processing", 0, Map.of("dailyCap", NODES.numberNode(0))))
                .isInstanceOf(InvalidSettingsException.class);
    }

    @Test
    void crossFieldValidationRunsOnTheMergedValues() {
        crossFieldErrors.add("too high for the plan");

        assertThatThrownBy(() -> settings.update("processing", 0, Map.of("dailyCap", NODES.numberNode(5))))
                .isInstanceOfSatisfying(InvalidSettingsException.class,
                        e -> assertThat(errors(e)).containsEntry("dailyCap", "too high for the plan"));
        verify(store, never()).write(anyString(), anyString(), anyInt());
    }

    @Test
    void aStaleVersionIsAConflictAndDropsTheCache() {
        when(store.write(anyString(), anyString(), anyInt())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> settings.update("processing", 0, Map.of("enabled", NODES.booleanNode(true))))
                .isInstanceOf(SettingsConflictException.class);
        verify(events, never()).publishEvent(any());
    }

    @Test
    void resetRemovesOneOverrideAtTheCurrentVersion() {
        stored("processing", """
                {"dailyCap": 20, "enabled": false}""");

        settings.reset("processing", "dailyCap");

        ArgumentCaptor<String> written = ArgumentCaptor.forClass(String.class);
        verify(store).write(eq("processing"), written.capture(), eq(3));
        JsonNode saved = json.readTree(written.getValue());
        assertThat(saved.has("dailyCap")).isFalse();
        assertThat(saved.get("enabled").booleanValue()).isFalse();
        assertThatThrownBy(() -> settings.reset("processing", "nope")).isInstanceOf(InvalidSettingsException.class);
    }

    @Test
    void readsAreCachedUntilInvalidated() {
        stored("processing", """
                {"enabled": false}""");

        settings.bool("processing", "enabled");
        settings.bool("processing", "enabled");
        verify(store, times(1)).find("processing");

        settings.invalidate();
        settings.bool("processing", "enabled");
        verify(store, times(2)).find("processing");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> errors(InvalidSettingsException e) {
        return (Map<String, String>) e.getProperties().get("errors");
    }

    private void stored(String section, String value) {
        when(store.find(section)).thenReturn(Optional.of(new SettingsStore.Row(value, 3)));
    }

    private static RuntimeSettings.FieldView field(RuntimeSettings.SectionView section, String name) {
        return section.fields().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
    }
}
