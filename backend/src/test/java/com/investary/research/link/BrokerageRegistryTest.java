package com.investary.research.link;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/** Checks the brokerages shipped in {@code application.yml}, not a copy of them. */
class BrokerageRegistryTest {

    private final BrokerageRegistry registry = new BrokerageRegistry(shippedProperties());

    @Test
    void shipsTheKnownBrokerages() {
        assertThat(registry.names()).containsExactly("TCBS", "SSI", "VNDIRECT", "VCBS", "MBS");
    }

    @ParameterizedTest
    @CsvSource({
            "research@tcbs.com.vn, TCBS",
            "research@mbs.com.vn, MBS",
            "news@email.mbs.com.vn, MBS",
            "news@EMAIL.MBS.COM.VN, MBS"})
    void identifiesSendersIncludingSubDomains(String sender, String brokerage) {
        assertThat(registry.identifySender(sender)).contains(brokerage);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "a@notmbs.com.vn",
            "a@mbs.com.vn.evil.example",
            "mbs.com.vn@evil.example",
            "mbs.com.vn"})
    void rejectsLookalikeSenders(String sender) {
        assertThat(registry.identifySender(sender)).isEmpty();
    }

    @Test
    void identifiesTheHostOfAReportPage() {
        assertThat(registry.identifyHost("www.mbs.com.vn")).contains("MBS");
        assertThat(registry.identifyHost("notmbs.com.vn")).isEmpty();
    }

    private static ResearchProperties shippedProperties() {
        StandardEnvironment environment = new StandardEnvironment();
        try {
            new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"))
                    .forEach(environment.getPropertySources()::addLast);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return Binder.get(environment).bind("investary.research", ResearchProperties.class).get();
    }
}
