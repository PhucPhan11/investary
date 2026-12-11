package com.investary.email.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;

import com.investary.document.TestPdfs;
import com.investary.document.application.DocumentService;
import com.investary.document.application.DuplicateDocumentException;
import com.investary.document.application.UploadDocumentCommand;
import com.investary.document.application.UploadOrigin;
import com.investary.document.domain.Document;
import com.investary.email.EmailProperties;
import com.investary.email.TestEmails;
import com.investary.email.application.EmailExceptions.DuplicateEmailException;
import com.investary.email.application.EmailExceptions.EmailTooLargeException;
import com.investary.email.application.EmailExceptions.InvalidEmailException;
import com.investary.email.domain.SourceAttachment;
import com.investary.email.domain.SourceMessage;
import com.investary.email.domain.SourceType;
import com.investary.email.parsing.ContentAnalyzer;
import com.investary.email.parsing.EmlParser;
import com.investary.email.parsing.TrackingLinkUnwrapper;
import com.investary.email.persistence.SourceAttachmentRepository;
import com.investary.email.persistence.SourceMessageRepository;
import com.investary.email.storage.EmailStorage;
import com.investary.research.application.ResearchIngestionService;
import com.investary.research.link.BrokerageRegistry;
import com.investary.research.provenance.ProvenanceRepository;
import com.investary.research.provenance.ProvenanceRepository.RelationshipType;

/**
 * The import pipeline's guards and failure handling with real parsing: upload validation, size limits, duplicates (also
 * when a concurrent import wins), clean-up of the stored file, and PDF attachments that cannot be added to the library.
 */
class EmailImportServiceTest {

    private static final UUID MESSAGE = UUID.randomUUID();

    private final EmailStorage storage = mock(EmailStorage.class);
    private final SourceMessageRepository messages = mock(SourceMessageRepository.class);
    private final SourceAttachmentRepository attachments = mock(SourceAttachmentRepository.class);
    private final BrokerageRegistry brokerages = mock(BrokerageRegistry.class);
    private final DocumentService documents = mock(DocumentService.class);
    private final ProvenanceRepository provenance = mock(ProvenanceRepository.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private EmailImportService service;

    @BeforeEach
    void setUp() {
        service = new EmailImportService(new EmlParser(), new ContentAnalyzer(new TrackingLinkUnwrapper()), storage, messages, attachments,
                mock(ResearchIngestionService.class), brokerages, documents, provenance, transactions,
                new EmailProperties(new EmailProperties.Storage(Path.of("unused")), DataSize.ofKilobytes(64)), events,
                Clock.fixed(Instant.parse("2026-11-01T02:00:00Z"), ZoneOffset.UTC));
        when(messages.findByContentSha256(anyString())).thenReturn(Optional.empty());
        when(brokerages.identifySender(any())).thenReturn(Optional.of("TCBS"));
        when(storage.store(any(), any())).thenReturn("2026/11/key.eml");
        when(transactions.execute(any())).thenReturn(MESSAGE);
        doAnswer(invocation -> {
            invocation.<Consumer<TransactionStatus>>getArgument(0).accept(null);
            return null;
        }).when(transactions).executeWithoutResult(any());
    }

    @Test
    void uploadsMustBeNonEmptySmallEnoughAndAnEmailFile() {
        byte[] eml = TestEmails.builder().text("Nội dung").build();

        assertThatThrownBy(() -> service.importEml((org.springframework.web.multipart.MultipartFile) null))
                .isInstanceOf(InvalidEmailException.class);
        assertThatThrownBy(() -> service.importEml(new MockMultipartFile("file", "a.eml", "message/rfc822", new byte[0])))
                .isInstanceOf(InvalidEmailException.class);
        assertThatThrownBy(() -> service.importEml(new MockMultipartFile("file", "a.eml", "message/rfc822", new byte[70 * 1024])))
                .isInstanceOf(EmailTooLargeException.class);
        assertThatThrownBy(() -> service.importEml(new MockMultipartFile("file", "a.pdf", "application/pdf", eml)))
                .isInstanceOf(InvalidEmailException.class).hasMessageContaining("Only .eml files");
        assertThatThrownBy(() -> service.importEml(new MockMultipartFile("file", null, null, eml)))
                .isInstanceOf(InvalidEmailException.class);

        assertThat(service.importEml(new MockMultipartFile("file", "saved.txt", "message/rfc822", eml))).isEqualTo(MESSAGE);
        assertThat(service.importEml(new MockMultipartFile("file", "TIN.EML", "application/octet-stream", eml))).isEqualTo(MESSAGE);
    }

    @Test
    void rawImportsAreCheckedForSizeEmptinessAndEmailHeaders() {
        assertThatThrownBy(() -> service.importRaw(new byte[65 * 1024], SourceType.GMAIL, "m.eml")).isInstanceOf(EmailTooLargeException.class);
        assertThatThrownBy(() -> service.importRaw(new byte[0], SourceType.GMAIL, "m.eml")).isInstanceOf(InvalidEmailException.class);
        assertThatThrownBy(() -> service.importRaw("no headers here".getBytes(StandardCharsets.US_ASCII), SourceType.GMAIL, "m.eml"))
                .isInstanceOf(InvalidEmailException.class);
        verify(storage, never()).store(any(), any());
    }

    @Test
    void identicalBytesAreADuplicateBeforeAnythingIsStored() {
        SourceMessage existing = mock(SourceMessage.class);
        UUID existingId = UUID.randomUUID();
        when(existing.getId()).thenReturn(existingId);
        when(messages.findByContentSha256(anyString())).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.importRaw(TestEmails.builder().text("x").build(), SourceType.GMAIL, "m.eml"))
                .isInstanceOfSatisfying(DuplicateEmailException.class, e -> assertThat(e.getExistingEmailId()).isEqualTo(existingId));
        verify(storage, never()).store(any(), any());
    }

    @Test
    void aConcurrentImportOfTheSameBytesIsReportedAsDuplicateAndTheFileRemoved() {
        SourceMessage winner = mock(SourceMessage.class);
        UUID winnerId = UUID.randomUUID();
        when(winner.getId()).thenReturn(winnerId);
        when(messages.findByContentSha256(anyString())).thenReturn(Optional.empty()).thenReturn(Optional.of(winner));
        when(transactions.execute(any())).thenThrow(new DataIntegrityViolationException("unique sha"));
        when(storage.delete("2026/11/key.eml")).thenThrow(new IllegalStateException("disk busy"));

        assertThatThrownBy(() -> service.importRaw(TestEmails.builder().text("x").build(), SourceType.GMAIL, "m.eml"))
                .isInstanceOfSatisfying(DuplicateEmailException.class, e -> assertThat(e.getExistingEmailId()).isEqualTo(winnerId));
        verify(storage).delete("2026/11/key.eml");
    }

    @Test
    void otherPersistenceFailuresAreRethrownAfterRemovingTheFile() {
        when(transactions.execute(any())).thenThrow(new DataIntegrityViolationException("other constraint"), new IllegalStateException("db"));

        assertThatThrownBy(() -> service.importRaw(TestEmails.builder().text("x").build(), SourceType.GMAIL, "m.eml"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> service.importRaw(TestEmails.builder().text("y").build(), SourceType.GMAIL, "m.eml"))
                .isInstanceOf(IllegalStateException.class);
        verify(storage, org.mockito.Mockito.times(2)).delete("2026/11/key.eml");
        verify(events, never()).publishEvent(any());
    }

    @Test
    void aFailingImportedEventDoesNotUndoTheImport() {
        doThrow(new IllegalStateException("listener failed")).when(events).publishEvent(any());

        assertThat(service.importRaw(TestEmails.builder().text("x").build(), SourceType.GMAIL, "m.eml")).isEqualTo(MESSAGE);
    }

    @Test
    void pdfAttachmentsAreAddedToTheLibraryOrMarkedWithAnImportError() {
        byte[] eml = TestEmails.builder().text("Báo cáo đính kèm")
                .attachment("bao-cao.pdf", "application/pdf", TestPdfs.pdf("first"))
                .attachment("ban-sao.pdf", "application/pdf", TestPdfs.pdf("second"))
                .attachment("broken.pdf", "application/pdf", TestPdfs.pdf("third"))
                .attachment("note.txt", "text/plain", "không phải PDF".getBytes(StandardCharsets.UTF_8))
                .build();
        SourceAttachment first = attachment(0);
        SourceAttachment second = attachment(1);
        SourceAttachment third = attachment(2);
        SourceAttachment text = attachment(3);
        SourceAttachment orphan = attachment(9);
        when(attachments.findBySourceMessageIdOrderByPosition(MESSAGE)).thenReturn(List.of(first, second, third, text, orphan));
        UUID newDocument = UUID.randomUUID();
        UUID existingDocument = UUID.randomUUID();
        Document created = mock(Document.class);
        when(created.getId()).thenReturn(newDocument);
        when(documents.upload(any())).thenReturn(created).thenThrow(new DuplicateDocumentException(existingDocument))
                .thenThrow(new IllegalStateException("storage full"));

        service.importRaw(eml, SourceType.GMAIL, "m.eml");

        ArgumentCaptor<UploadDocumentCommand> uploads = ArgumentCaptor.forClass(UploadDocumentCommand.class);
        verify(documents, org.mockito.Mockito.times(3)).upload(uploads.capture());
        assertThat(uploads.getAllValues()).extracting(UploadDocumentCommand::originalFilename)
                .containsExactly("bao-cao.pdf", "ban-sao.pdf", "broken.pdf");
        assertThat(uploads.getAllValues()).allSatisfy(c -> {
            assertThat(c.origin()).isEqualTo(UploadOrigin.EMAIL_ATTACHMENT);
            assertThat(c.brokerageCompany()).isEqualTo("TCBS");
        });
        verify(first).linkDocument(newDocument);
        verify(second).linkDocument(existingDocument);
        verify(third).recordImportError("The PDF attachment could not be added to the document library");
        verify(provenance).record(MESSAGE, newDocument, RelationshipType.ATTACHMENT, null, first.getId());
        verify(provenance).record(MESSAGE, existingDocument, RelationshipType.ATTACHMENT, null, second.getId());
        verify(text, never()).linkDocument(any());
    }

    @Test
    void storedFilenamesArePlainNamesWithoutPathsOrControlCharacters() {
        assertThat(EmailImportService.sanitizeFilename(null)).isEqualTo("email.eml");
        assertThat(EmailImportService.sanitizeFilename("C:\\Users\\me\\tin.eml")).isEqualTo("tin.eml");
        assertThat(EmailImportService.sanitizeFilename("../../etc/\u0007bad.eml ")).isEqualTo("bad.eml");
        assertThat(EmailImportService.sanitizeFilename("folder/")).isEqualTo("email.eml");
        assertThat(EmailImportService.sanitizeFilename("a".repeat(300) + ".eml")).hasSize(255);
    }

    private SourceAttachment attachment(int position) {
        SourceAttachment attachment = mock(SourceAttachment.class);
        UUID id = UUID.randomUUID();
        when(attachment.getId()).thenReturn(id);
        when(attachment.getPosition()).thenReturn(position);
        when(attachments.findById(id)).thenReturn(Optional.of(attachment));
        return attachment;
    }
}
