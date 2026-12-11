package com.investary.portfolio.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.investary.portfolio.application.PortfolioCommands.InstrumentCommand;
import com.investary.portfolio.application.PortfolioCommands.PriceCommand;
import com.investary.portfolio.application.PortfolioExceptions.DuplicateInstrumentException;
import com.investary.portfolio.application.PortfolioExceptions.DuplicatePriceException;
import com.investary.portfolio.application.PortfolioExceptions.FutureDateException;
import com.investary.portfolio.application.PortfolioExceptions.InstrumentInUseException;
import com.investary.portfolio.application.PortfolioExceptions.InstrumentNotFoundException;
import com.investary.portfolio.application.PortfolioExceptions.PriceNotFoundException;
import com.investary.portfolio.application.PortfolioViews.InstrumentView;
import com.investary.portfolio.application.PortfolioViews.PriceView;
import com.investary.portfolio.domain.Exchange;
import com.investary.portfolio.domain.Instrument;
import com.investary.portfolio.domain.InstrumentPrice;
import com.investary.portfolio.domain.InstrumentType;
import com.investary.portfolio.persistence.InstrumentPriceRepository;
import com.investary.portfolio.persistence.InstrumentRepository;
import com.investary.portfolio.persistence.PortfolioTransactionRepository;

class InstrumentServiceTest {

    /** 20:00 UTC is already the next day in Ho Chi Minh City (UTC+7). */
    private static final Instant NOW = Instant.parse("2026-10-30T20:00:00Z");
    private static final UUID ID = new UUID(9, 9);

    private final InstrumentRepository instruments = mock(InstrumentRepository.class);
    private final InstrumentPriceRepository prices = mock(InstrumentPriceRepository.class);
    private final PortfolioTransactionRepository transactions = mock(PortfolioTransactionRepository.class);
    private final InstrumentService service = new InstrumentService(instruments, prices, transactions, Clock.fixed(NOW, ZoneOffset.UTC));

    private Instrument existing;

    @BeforeEach
    void setUp() {
        when(instruments.saveAndFlush(any(Instrument.class))).thenAnswer(call -> call.getArgument(0));
        when(prices.saveAndFlush(any(InstrumentPrice.class))).thenAnswer(call -> call.getArgument(0));
        existing = new Instrument(NOW);
        existing.update("FPT", "FPT Corp", InstrumentType.STOCK, Exchange.HOSE, "VND", List.of(), NOW);
        when(instruments.findById(ID)).thenReturn(Optional.of(existing));
    }

    @Test
    void createNormalisesSymbolCurrencyAndAliases() {
        InstrumentView view = service.create(new InstrumentCommand(" hpg ", " Hòa Phát ", InstrumentType.STOCK, Exchange.HOSE, null,
                Arrays.asList(" Hoa Phat ", null, "  ", "Hoa Phat", "HPG Group")));

        assertThat(view.symbol()).isEqualTo("HPG");
        assertThat(view.name()).isEqualTo("Hòa Phát");
        assertThat(view.currency()).isEqualTo("VND");
        assertThat(view.aliases()).containsExactly("Hoa Phat", "HPG Group");
    }

    @Test
    void createRejectsADuplicateSymbol() {
        when(instruments.existsBySymbol("HPG")).thenReturn(true);

        assertThatThrownBy(() -> service.create(command("hpg", "VND"))).isInstanceOf(DuplicateInstrumentException.class);
        verify(instruments, never()).saveAndFlush(any());
    }

    @Test
    void updateRejectsAnotherInstrumentsSymbol() {
        when(instruments.existsBySymbolAndIdNot("VNM", ID)).thenReturn(true);

        assertThatThrownBy(() -> service.update(ID, command("VNM", "VND"))).isInstanceOf(DuplicateInstrumentException.class);
    }

    @Test
    void currencyCanOnlyChangeWhileTheInstrumentHasNoTransactions() {
        when(transactions.existsByInstrumentId(ID)).thenReturn(true);

        assertThatThrownBy(() -> service.update(ID, command("FPT", "usd"))).isInstanceOf(InstrumentInUseException.class);
        assertThat(service.update(ID, command("FPT", " vnd ")).name()).isEqualTo("Renamed");

        when(transactions.existsByInstrumentId(ID)).thenReturn(false);
        assertThat(service.update(ID, command("FPT", "usd")).currency()).isEqualTo("USD");
        assertThat(service.update(ID, new InstrumentCommand("FPT", "x", InstrumentType.STOCK, Exchange.HOSE, "EUR", null)).aliases())
                .isEmpty();
    }

    @Test
    void unknownInstrumentsAreNotFound() {
        UUID other = UUID.randomUUID();
        when(instruments.findById(other)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(other, command("FPT", null))).isInstanceOf(InstrumentNotFoundException.class);
        assertThatThrownBy(() -> service.delete(other)).isInstanceOf(InstrumentNotFoundException.class);
        assertThatThrownBy(() -> service.addPrice(other, price(LocalDate.parse("2026-10-30"), null)))
                .isInstanceOf(InstrumentNotFoundException.class);
    }

    @Test
    void anInstrumentWithTransactionsCannotBeDeleted() {
        when(transactions.existsByInstrumentId(ID)).thenReturn(true);
        assertThatThrownBy(() -> service.delete(ID)).isInstanceOf(InstrumentInUseException.class);
        verify(instruments, never()).delete(any());

        when(transactions.existsByInstrumentId(ID)).thenReturn(false);
        service.delete(ID);
        verify(instruments).delete(existing);
    }

    @Test
    void pricesAreDatedInTheMarketZone() {
        PriceView today = service.addPrice(ID, price(LocalDate.parse("2026-10-31"), "  "));

        assertThat(today.asOf()).isEqualTo(LocalDate.parse("2026-10-31"));
        assertThat(today.source()).isEqualTo("TCBS app");
        assertThat(today.note()).isNull();
        assertThat(service.addPrice(ID, price(LocalDate.parse("2026-10-30"), " đóng cửa ")).note()).isEqualTo("đóng cửa");
        assertThat(service.addPrice(ID, price(LocalDate.parse("2026-10-29"), null)).note()).isNull();
        assertThatThrownBy(() -> service.addPrice(ID, price(LocalDate.parse("2026-11-01"), null))).isInstanceOf(FutureDateException.class);
    }

    @Test
    void aSecondPriceForTheSameDayAndSourceIsRejected() {
        when(prices.existsByInstrumentIdAndAsOfAndSource(ID, LocalDate.parse("2026-10-30"), "TCBS app")).thenReturn(true);

        assertThatThrownBy(() -> service.addPrice(ID, price(LocalDate.parse("2026-10-30"), null))).isInstanceOf(DuplicatePriceException.class);
    }

    @Test
    void deletingAPriceOfAnotherInstrumentIsNotFound() {
        UUID priceId = UUID.randomUUID();
        when(prices.findByIdAndInstrumentId(priceId, ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deletePrice(ID, priceId)).isInstanceOf(PriceNotFoundException.class);
        verify(prices, never()).delete(any());
    }

    private static InstrumentCommand command(String symbol, String currency) {
        return new InstrumentCommand(symbol, "Renamed", InstrumentType.STOCK, Exchange.HOSE, currency, List.of());
    }

    private static PriceCommand price(LocalDate asOf, String note) {
        return new PriceCommand(new BigDecimal("12345"), asOf, " TCBS app ", note);
    }
}
