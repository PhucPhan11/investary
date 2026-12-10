package com.investary.vault;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.investary.TestDatabase;
import com.investary.knowledge.FakeAiConfiguration;
import com.investary.knowledge.KnowledgeSourceType;
import com.investary.knowledge.KnowledgeTestSupport;
import com.investary.knowledge.ScriptedChatModel;
import com.investary.knowledge.index.KnowledgeIndexProcessor;
import com.investary.knowledge.index.KnowledgeIndexQueue;
import com.investary.knowledge.search.HybridSearchService;
import com.investary.knowledge.search.ResearchAvailabilityService;
import com.investary.knowledge.search.SearchFilters;
import com.investary.knowledge.search.SearchHit;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Personal notes end to end on PostgreSQL: sync from the notes folder, indexing as NOTE sources, search with per-entry dates,
 * exclusion from portfolio research and daily briefs, notebooks over notes, and removal. Fixtures are synthetic
 * ({@code src/test/resources/notes}); the models are fakes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FakeAiConfiguration.class)
@TestPropertySource(locations = "classpath:fake-ai.properties")
@Testcontainers(disabledWithoutDocker = true)
class VaultIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = TestDatabase.container();

    static final Path STORAGE = createTempDir();
    static final Path ROOT = STORAGE.resolve("notes");

    private static final Pattern SOURCE = Pattern.compile("<source id=\"(S\\d+)\"([^>]*)>\\n(.*?)\\n</source>", Pattern.DOTALL);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("investary.storage.root", () -> STORAGE.resolve("documents").toString());
        registry.add("investary.email.storage.root", () -> STORAGE.resolve("emails").toString());
        registry.add("investary.vault.root", ROOT::toString);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    KnowledgeIndexQueue indexQueue;

    @Autowired
    KnowledgeIndexProcessor indexProcessor;

    @Autowired
    HybridSearchService search;

    @Autowired
    ResearchAvailabilityService availability;

    @Autowired
    ScriptedChatModel chatModel;

    private final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("delete from notebooks");
        jdbc.update("delete from vault_notes");
        deleteRecursively(ROOT);
        copyFixtures();
        chatModel.reset();
    }

    @Test
    void syncAddsNotesOnceAndNeverExposesPaths() throws Exception {
        JsonNode first = send(post("/api/v1/notes/sync"), 200);
        assertThat(first.path("rootFound").asBoolean()).isTrue();
        assertThat(first.path("added").asInt()).isEqualTo(3);
        assertThat(first.path("invalid").asInt()).isEqualTo(1); // tickers/not-a-ticker.md
        assertThat(first.path("scanned").asInt()).isEqualTo(4); // reports/ and the .txt file are not read

        JsonNode again = send(post("/api/v1/notes/sync"), 200);
        assertThat(again.path("added").asInt()).isZero();
        assertThat(again.path("updated").asInt()).isZero();
        assertThat(again.path("unchanged").asInt()).isEqualTo(3);

        String list = raw(get("/api/v1/notes"));
        assertThat(list).doesNotContain(ROOT.toString().replace('\\', '/')).doesNotContain(".md").doesNotContain("relativePath");
        JsonNode tickers = send(get("/api/v1/notes?kind=TICKER"), 200);
        assertThat(tickers.path("totalElements").asInt()).isEqualTo(1);
        JsonNode qqx = tickers.path("content").get(0);
        assertThat(qqx.path("ticker").asString()).isEqualTo("QQX");
        assertThat(qqx.path("noteDate").asString()).isEqualTo("2026-11-05");
        assertThat(qqx.path("entryCount").asInt()).isEqualTo(2);

        JsonNode detail = send(get("/api/v1/notes/" + qqx.path("id").asString()), 200);
        assertThat(detail.path("sections").findValuesAsString("label")).contains("2026-11-05: Kết quả quý 3");
        assertThat(raw(get("/api/v1/notes/" + qqx.path("id").asString()))).doesNotContain("**").doesNotContain("[[");

        JsonNode overview = send(get("/api/v1/notes/overview"), 200);
        assertThat(overview.path("total").asInt()).isEqualTo(3);
        assertThat(overview.path("byKind").path("DAILY").asInt()).isEqualTo(1);

        send(get("/api/v1/notes/" + UUID.randomUUID()), 404);
    }

    @Test
    void notesAreSearchableWithEntryDatesButNotPortfolioResearchOrBriefs() throws Exception {
        send(post("/api/v1/notes/sync"), 200);
        KnowledgeTestSupport.indexAll(indexQueue, indexProcessor);

        UUID qqx = noteId("QQX");
        JsonNode status = send(get("/api/v1/knowledge/notes/" + qqx), 200);
        assertThat(status.path("status").asString()).isEqualTo("INDEXED");

        List<SearchHit> hits = search.search("Biên gộp dây chuyền lò hơi QQX", SearchFilters.NONE, 10).hits();
        assertThat(hits).isNotEmpty().allSatisfy(hit -> assertThat(hit.sourceType()).isEqualTo(KnowledgeSourceType.NOTE));
        SearchHit entry = hits.stream().filter(hit -> "2026-10-24: Khuyến nghị trong bản tin".equals(hit.section())).findFirst().orElseThrow();
        assertThat(entry.sourceId()).isEqualTo(qqx);
        assertThat(entry.brokerage()).isNull();
        assertThat(entry.sourceTicker()).isEqualTo("QQX");
        assertThat(entry.publishedOn()).isEqualTo(LocalDate.parse("2026-10-24"));
        assertThat(entry.dateBasis()).isEqualTo("NOTE_ENTRY");

        assertThat(search.search("Biên gộp dây chuyền lò hơi QQX", SearchFilters.RESEARCH_ONLY, 10).hits()).isEmpty();
        assertThat(search.search("Biên gộp dây chuyền lò hơi QQX", new SearchFilters("QQX", null, null, null, null).withoutNotes(), 10)
                .hits()).isEmpty();

        Instant now = Instant.now();
        assertThat(availability.available(Instant.EPOCH, now.plus(Duration.ofDays(1)), now.plus(Duration.ofDays(1))))
                .noneMatch(source -> source.sourceType() == KnowledgeSourceType.NOTE);
    }

    @Test
    void changedNotesAreRequeuedAndDeletedNotesLeaveTheIndex() throws Exception {
        send(post("/api/v1/notes/sync"), 200);
        KnowledgeTestSupport.indexAll(indexQueue, indexProcessor);
        UUID qqx = noteId("QQX");

        Files.writeString(ROOT.resolve("tickers/QQX.md"), "\n### [[invest/daily/2026/11/2026-11-20|2026-11-20]]: Tin mới\n"
                + "- Công ty công bố cổ tức tiền mặt giả lập.\n", java.nio.file.StandardOpenOption.APPEND);
        Files.delete(ROOT.resolve("themes/xuat-khau-gia-lap.md"));

        JsonNode result = send(post("/api/v1/notes/sync"), 200);
        assertThat(result.path("updated").asInt()).isEqualTo(1);
        assertThat(result.path("removed").asInt()).isEqualTo(1);
        assertThat(result.path("unchanged").asInt()).isEqualTo(1);

        assertThat(jdbc.queryForObject("select status from knowledge_sources where vault_note_id = ?", String.class, qqx))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select count(*) from knowledge_sources where source_type = 'NOTE'", Integer.class)).isEqualTo(2);

        KnowledgeTestSupport.processQueued(indexQueue, indexProcessor);
        List<SearchHit> hits = search.search("cổ tức tiền mặt giả lập QQX", SearchFilters.NONE, 5).hits();
        assertThat(hits).anySatisfy(hit -> assertThat(hit.publishedOn()).isEqualTo(LocalDate.parse("2026-11-20")));
    }

    @Test
    void notebookOverNotesCitesThemAsPersonalNotes() throws Exception {
        send(post("/api/v1/notes/sync"), 200);
        KnowledgeTestSupport.indexAll(indexQueue, indexProcessor);
        UUID qqx = noteId("QQX");

        UUID notebook = UUID.fromString(send(post("/api/v1/notebooks"), Map.of("title", "QQX"), 201).path("id").asString());
        JsonNode detail = send(post("/api/v1/notebooks/" + notebook + "/sources"), Map.of("noteIds", List.of(qqx)), 200);
        assertThat(detail.path("sources")).hasSize(1);
        assertThat(detail.path("sources").get(0).path("sourceType").asString()).isEqualTo("NOTE");
        assertThat(detail.path("sources").get(0).path("indexState").asString()).isEqualTo("INDEXED");
        assertThat(detail.path("searchableSources").asInt()).isEqualTo(1);

        chatModel.reply(prompt -> {
            Matcher matcher = SOURCE.matcher(prompt.getContents());
            String label = null;
            while (matcher.find()) {
                assertThat(matcher.group(2)).contains("type=\"personal note\"").doesNotContain("publisher=");
                if (matcher.group(3).contains("Biên gộp")) {
                    label = matcher.group(1);
                }
            }
            return "{\"answer\":\"Theo ghi chú của bạn, biên gộp tăng nhờ dây chuyền lò hơi mới [" + label
                    + "].\",\"evidenceStatus\":\"SUPPORTED\"}";
        });
        JsonNode answer = send(post("/api/v1/notebooks/" + notebook + "/ask"), Map.of("question", "Ghi chú nói gì về biên gộp QQX?"), 200);
        JsonNode citations = answer.path("answer").path("citations");
        assertThat(citations).isNotEmpty();
        citations.forEach(c -> {
            assertThat(c.path("sourceType").asString()).isEqualTo("NOTE");
            assertThat(c.path("sourceId").asString()).isEqualTo(qqx.toString());
        });
        assertThat(chatModel.lastPrompt().getContents()).contains("type=\"personal note\"");

        // The note is deleted: the notebook loses the source, the stored citation copy stays but is unavailable.
        Files.delete(ROOT.resolve("tickers/QQX.md"));
        send(post("/api/v1/notes/sync"), 200);
        assertThat(send(get("/api/v1/notebooks/" + notebook), 200).path("sources")).isEmpty();
        JsonNode messages = send(get("/api/v1/notebooks/" + notebook + "/messages"), 200);
        JsonNode kept = messages.get(1).path("citations");
        assertThat(kept).isNotEmpty();
        assertThat(kept.get(0).path("sourceType").asString()).isEqualTo("NOTE");
        assertThat(kept.get(0).path("available").asBoolean()).isFalse();
    }

    private UUID noteId(String ticker) throws Exception {
        return UUID.fromString(send(get("/api/v1/notes?ticker=" + ticker + "&kind=TICKER"), 200).path("content").get(0).path("id").asString());
    }

    private JsonNode send(MockHttpServletRequestBuilder request, int status) throws Exception {
        return send(request, null, status);
    }

    private JsonNode send(MockHttpServletRequestBuilder request, Object body, int status) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        var result = mvc.perform(request).andReturn().getResponse();
        result.setCharacterEncoding("UTF-8");
        String response = result.getContentAsString();
        assertThat(result.getStatus()).as(response).isEqualTo(status);
        return response.isBlank() ? json.createObjectNode() : json.readTree(response);
    }

    private String raw(MockHttpServletRequestBuilder request) throws Exception {
        var result = mvc.perform(request).andReturn().getResponse();
        result.setCharacterEncoding("UTF-8");
        return result.getContentAsString();
    }

    private static void copyFixtures() throws IOException, URISyntaxException {
        Path fixtures = Path.of(VaultIntegrationTest.class.getResource("/notes").toURI());
        try (Stream<Path> files = Files.walk(fixtures)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path target = ROOT.resolve(fixtures.relativize(file).toString());
                Files.createDirectories(target.getParent());
                Files.copy(file, target);
            }
        }
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> files = Files.walk(path)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }
    }

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("investary-vault-test");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
