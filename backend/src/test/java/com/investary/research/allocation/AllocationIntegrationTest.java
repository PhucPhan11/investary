package com.investary.research.allocation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.investary.TestDatabase;
import com.investary.document.TestPdfs;
import com.investary.document.application.DocumentService;
import com.investary.document.application.UploadDocumentCommand;
import com.investary.document.domain.ReportType;
import com.investary.research.application.AllocationService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Allocation reports end to end on PostgreSQL: extraction on upload, the merged weekly timeline (report vs chart weeks),
 * idempotent re-extraction, rescan, and removal with the document. PDFs are synthetic ({@link TestAllocationPdfs}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AllocationIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = TestDatabase.container();

    static final Path STORAGE = createTempDir();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("investary.storage.root", () -> STORAGE.resolve("documents").toString());
        registry.add("investary.email.storage.root", () -> STORAGE.resolve("emails").toString());
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JsonMapper json;

    @Autowired
    DocumentService documents;

    @Autowired
    AllocationService allocations;

    private static final List<String[]> CHART = List.of(
            new String[] {"20/12", "60–70%"},
            new String[] {"27/12", "50–60%"},
            new String[] {"03/01", "50–60%"},
            new String[] {"10/01", "40–50%"});

    @BeforeEach
    void clean() {
        jdbc.queryForList("select id from document", UUID.class).forEach(documents::delete);
    }

    @Test
    void extractsAnUploadedReportAndMergesWeeksFromItsChart() throws Exception {
        UUID january10 = upload("20250110_BaoCao.pdf", TestAllocationPdfs.report("10/01/2025", "GIẢM TỶ TRỌNG CỔ PHIẾU", "40–50%",
                "50–60%", CHART));
        // The 03/01 report says 45–55%; the later chart prints 50–60% for that week.
        UUID january3 = upload("renamed.pdf", TestAllocationPdfs.report("03/01/2025", "DUY TRÌ VỊ THẾ", "45–55%", "45–55%", List.of()));

        assertThat(jdbc.queryForObject("select count(*) from allocation_recommendations", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from allocation_history_points", Integer.class)).isEqualTo(4);

        JsonNode overview = overview("?brokerage=TCBS");
        assertThat(overview.get("brokerage").asString()).isEqualTo("TCBS");
        assertThat(overview.get("reportCount").asInt()).isEqualTo(2);
        JsonNode latest = overview.get("latest");
        assertThat(latest.get("documentId").asString()).isEqualTo(january10.toString());
        assertThat(latest.get("reportDate").asString()).isEqualTo("2025-01-10");
        assertThat(latest.get("stance").asString()).isEqualTo("GIẢM TỶ TRỌNG CỔ PHIẾU");
        assertThat(latest.get("summary").asString()).isEqualTo("Thị trường biến động, giữ kỷ luật phân bổ.");
        assertThat(latest.get("stockMin").asInt()).isEqualTo(40);
        assertThat(latest.get("cashMax").asInt()).isEqualTo(60);
        assertThat(latest.get("vnindexClose").decimalValue()).isEqualByComparingTo("1250.40");
        assertThat(latest.toString()).doesNotContain("storage").doesNotContain(".pdf");

        JsonNode weeks = overview.get("weeks");
        assertThat(weeks).hasSize(4);
        assertWeek(weeks.get(0), "2025-01-10", "REPORT", 40, 50, january10, false);
        assertWeek(weeks.get(1), "2025-01-03", "REPORT", 45, 55, january3, true);
        assertWeek(weeks.get(2), "2024-12-27", "CHART", 50, 60, january10, false);
        assertWeek(weeks.get(3), "2024-12-20", "CHART", 60, 70, january10, false);
        assertThat(weeks.get(3).get("cashMin").asInt()).isEqualTo(30);
        assertThat(weeks.get(3).get("sourceReportDate").asString()).isEqualTo("2025-01-10");
        assertThat(weeks.get(3).get("stance").isNull()).isTrue();

        // Without a brokerage, the newest report's brokerage is shown.
        assertThat(overview("").get("brokerage").asString()).isEqualTo("TCBS");
        assertThat(overview("?brokerage=OTHER").get("latest").isNull()).isTrue();
    }

    @Test
    void reExtractionIsIdempotentAndDeletingTheDocumentRemovesTheRow() {
        UUID id = upload("a.pdf", TestAllocationPdfs.report("10/01/2025", "GIẢM TỶ TRỌNG CỔ PHIẾU", "40–50%", "50–60%", CHART));

        assertThat(allocations.extract(id)).isEqualTo(AllocationService.Outcome.STORED);
        assertThat(allocations.extract(id)).isEqualTo(AllocationService.Outcome.STORED);
        assertThat(jdbc.queryForObject("select count(*) from allocation_recommendations", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from allocation_history_points", Integer.class)).isEqualTo(4);

        documents.delete(id);
        assertThat(jdbc.queryForObject("select count(*) from allocation_recommendations", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from allocation_history_points", Integer.class)).isZero();
    }

    @Test
    void ignoresOtherPdfsAndStoresNothingForAnInvalidSplit() throws Exception {
        upload("other.pdf", TestPdfs.pdf("other"));
        upload("text.pdf", TestAllocationPdfs.pdf(List.of(new TestAllocationPdfs.Text("BÁO CÁO NGÀNH NGÂN HÀNG", 40, 40))));
        upload("bad.pdf", TestAllocationPdfs.report("10/01/2025", "GIẢM TỶ TRỌNG CỔ PHIẾU", "40–50%", "40–50%", List.of()));
        assertThat(jdbc.queryForObject("select count(*) from allocation_recommendations", Integer.class)).isZero();

        JsonNode empty = overview("");
        assertThat(empty.get("latest").isNull()).isTrue();
        assertThat(empty.get("weeks")).isEmpty();
    }

    @Test
    void rescanFindsReportsAddedBeforeTheFeature() throws Exception {
        upload("a.pdf", TestAllocationPdfs.report("10/01/2025", "GIẢM TỶ TRỌNG CỔ PHIẾU", "40–50%", "50–60%", CHART));
        upload("bad.pdf", TestAllocationPdfs.report("03/01/2025", "DUY TRÌ VỊ THẾ", "40–50%", "40–50%", List.of()));
        upload("other.pdf", TestPdfs.pdf("other"));
        jdbc.update("delete from allocation_recommendations");

        String body = mvc.perform(post("/api/v1/allocations/rescan")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode result = json.readTree(body);

        assertThat(result.get("scanned").asInt()).isEqualTo(3);
        assertThat(result.get("found").asInt()).isEqualTo(1);
        assertThat(result.get("unparsed").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from allocation_recommendations", Integer.class)).isEqualTo(1);
    }

    @Test
    void rescanIsLocalOnly() throws Exception {
        mvc.perform(post("/api/v1/allocations/rescan").with(request -> {
            request.setRemoteAddr("203.0.113.7");
            return request;
        })).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/allocations").with(request -> {
            request.setRemoteAddr("203.0.113.7");
            return request;
        })).andExpect(status().isOk());
    }

    private UUID upload(String name, byte[] pdf) {
        return documents.upload(new UploadDocumentCommand(new ByteArrayResource(pdf), name, "TCBS", ReportType.OTHER, null, null)).getId();
    }

    private JsonNode overview(String query) throws Exception {
        String body = mvc.perform(get("/api/v1/allocations" + query)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private static void assertWeek(JsonNode week, String date, String basis, int stockMin, int stockMax, UUID source, boolean differs) {
        assertThat(week.get("week").asString()).isEqualTo(date);
        assertThat(week.get("basis").asString()).isEqualTo(basis);
        assertThat(week.get("stockMin").asInt()).isEqualTo(stockMin);
        assertThat(week.get("stockMax").asInt()).isEqualTo(stockMax);
        assertThat(week.get("cashMin").asInt()).isEqualTo(100 - stockMax);
        assertThat(week.get("sourceDocumentId").asString()).isEqualTo(source.toString());
        assertThat(week.get("chartDiffers").asBoolean()).isEqualTo(differs);
    }

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("investary-allocation-test");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
