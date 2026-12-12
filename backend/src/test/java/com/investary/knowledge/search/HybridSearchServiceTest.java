package com.investary.knowledge.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import com.investary.knowledge.IndexVersion;
import com.investary.knowledge.KnowledgeSourceType;
import com.investary.knowledge.TestKnowledgeProperties;
import com.investary.knowledge.embedding.EmbeddingService;
import com.investary.knowledge.search.SearchHit.MatchType;
import com.investary.research.link.BrokerageRegistry;
import com.investary.research.link.ResearchProperties;

/**
 * Fusion and filtering of the two retrieval legs, with the database legs replaced by fixed candidate lists.
 * Search settings: at least 0.35 similarity, 3 chunks per source.
 */
class HybridSearchServiceTest {

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private final HybridSearchService search = new HybridSearchService(jdbc, embeddings,
            new IndexVersion(TestKnowledgeProperties.defaults()),
            new BrokerageRegistry(new ResearchProperties(List.of(new ResearchProperties.Brokerage("SSI", List.of("ssi.com.vn")),
                    new ResearchProperties.Brokerage("TCBS", List.of("tcbs.com.vn"))))),
            TestKnowledgeProperties.defaults());

    /** Brokerage filter (or "" for none) → candidates of each leg. */
    private final Map<String, List<SearchHit>> lexical = new HashMap<>();
    private final Map<String, List<SearchHit>> vector = new HashMap<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class))).thenAnswer(call -> {
            String sql = call.getArgument(0);
            MapSqlParameterSource params = call.getArgument(1);
            String brokerage = params.hasValue("brokerage") ? (String) params.getValue("brokerage") : "";
            Map<String, List<SearchHit>> leg = sql.contains("websearch_to_tsquery") ? lexical : vector;
            return leg.getOrDefault(brokerage, List.of());
        });
    }

    @Test
    void anEmptyScopeNeverQueries() {
        SearchResult result = search.search("FPT lợi nhuận", SearchFilters.NONE.scopedTo(Set.of(), Set.of()), 5);

        assertThat(result.hits()).isEmpty();
        assertThat(result.mode()).isEqualTo(SearchResult.Mode.LEXICAL_ONLY);
        verify(jdbc, never()).query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
    }

    @Test
    void anEmbeddingFailureFallsBackToLexicalOnly() {
        when(embeddings.isAvailable()).thenReturn(true);
        when(embeddings.embedQuery(anyString())).thenThrow(new IllegalStateException("connection refused to http://10.0.0.5"));
        lexical.put("", List.of(hit("FPT cập nhật", "Lợi nhuận FPT tăng.", List.of("FPT"), null, null)));

        SearchResult result = search.search("FPT lợi nhuận", SearchFilters.NONE, 5);

        assertThat(result.mode()).isEqualTo(SearchResult.Mode.LEXICAL_ONLY);
        assertThat(result.hits()).extracting(SearchHit::title).containsExactly("FPT cập nhật");
    }

    @Test
    void chunksAboutOtherTickersOrWithFewQuestionTermsAreDropped() {
        SearchHit otherTicker = hit("FRT cập nhật", "Lợi nhuận FRT quý 3 tăng.", List.of("FRT"), null, null);
        SearchHit named = hit("FPT cập nhật", "Doanh thu ổn định.", List.of("FPT"), null, null);
        SearchHit terms = hit("Bản tin", "Lợi nhuận quý 3 của tập đoàn công nghệ tăng mạnh.", List.of(), null, null);
        SearchHit unrelated = hit("Bản tin", "Thanh khoản thị trường giảm.", List.of(), null, null);
        lexical.put("", List.of(otherTicker, terms, named, unrelated));

        SearchResult result = search.search("FPT lợi nhuận quý", SearchFilters.NONE, 5);

        assertThat(result.mode()).isEqualTo(SearchResult.Mode.LEXICAL_ONLY);
        assertThat(result.hits()).extracting(SearchHit::title).containsExactly("FPT cập nhật", "Bản tin");
        assertThat(result.hits().getFirst().matchedBy()).containsExactlyInAnyOrder(MatchType.LEXICAL, MatchType.TICKER);
        assertThat(result.hits().get(1).matchedBy()).containsExactly(MatchType.LEXICAL);
    }

    @Test
    void vectorHitsCountOnlyAboveTheSimilarityThreshold() {
        when(embeddings.isAvailable()).thenReturn(true);
        when(embeddings.embedQuery(anyString())).thenReturn(new float[] {0.1f, 0.2f});
        SearchHit close = hit("Gần nghĩa", "Biên lợi nhuận cải thiện.", List.of(), null, 0.82);
        SearchHit both = hit("Cả hai", "Triển vọng ngành bán lẻ.", List.of(), null, 0.6);
        SearchHit far = hit("Xa nghĩa", "Thời tiết.", List.of(), null, 0.1);
        vector.put("", List.of(close, both, far));
        lexical.put("", List.of(both));

        SearchResult result = search.search("triển vọng ngành bán lẻ", SearchFilters.NONE, null);

        assertThat(result.mode()).isEqualTo(SearchResult.Mode.HYBRID);
        assertThat(result.hits()).extracting(SearchHit::title).containsExactly("Cả hai", "Gần nghĩa");
        assertThat(result.hits().getFirst().matchedBy()).containsExactlyInAnyOrder(MatchType.VECTOR, MatchType.LEXICAL);
    }

    @Test
    void aQuestionOfOnlyStopWordsSkipsTheLexicalLeg() {
        when(embeddings.isAvailable()).thenReturn(true);
        when(embeddings.embedQuery(anyString())).thenReturn(new float[] {0.1f});
        vector.put("", List.of(hit("Gần nghĩa", "Nội dung.", List.of(), null, 0.9)));

        SearchResult result = search.search("what is the", SearchFilters.NONE, 5);

        assertThat(result.hits()).hasSize(1);
        verify(jdbc).query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
    }

    @Test
    void oneSourceContributesAtMostThreeChunksAndTheLimitIsKept() {
        UUID source = UUID.randomUUID();
        List<SearchHit> chunks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            chunks.add(hit(source, "FPT phần " + i, "FPT doanh thu.", List.of("FPT"), null));
        }
        chunks.add(hit("FPT khác", "FPT lợi nhuận.", List.of("FPT"), null, null));
        lexical.put("", chunks);

        assertThat(search.search("FPT doanh thu", SearchFilters.NONE, 10).hits())
                .filteredOn(h -> h.knowledgeSourceId().equals(source)).hasSize(3);
        assertThat(search.search("FPT doanh thu", SearchFilters.NONE, 2).hits()).hasSize(2);
    }

    @Test
    void namedBrokeragesAreSearchedSeparatelyAndGapsAreReported() {
        lexical.put("SSI", List.of(hit("SSI về FPT", "FPT lợi nhuận tăng.", List.of("FPT"), null, null)));

        SearchResult result = search.search("SSI và TCBS nói gì về FPT", SearchFilters.NONE, 6);

        assertThat(result.hits()).extracting(SearchHit::title).containsExactly("SSI về FPT");
        assertThat(result.coverageGaps()).containsExactly("TCBS");
    }

    @Test
    void withoutEvidenceFromAnyNamedBrokerageAllSourcesAreSearched() {
        lexical.put("", List.of(hit("VND về FPT", "FPT lợi nhuận tăng.", List.of("FPT"), null, null)));

        SearchResult anyBrokerage = search.search("SSI nói gì về FPT", SearchFilters.NONE, 6);
        SearchResult onlySsi = search.search("FPT", SearchFilters.NONE.withBrokerage("SSI"), 6);

        assertThat(anyBrokerage.hits()).extracting(SearchHit::title).containsExactly("VND về FPT");
        assertThat(anyBrokerage.coverageGaps()).containsExactly("SSI");
        assertThat(onlySsi.hits()).as("an explicit brokerage filter never widens").isEmpty();
    }

    private static SearchHit hit(String title, String content, List<String> tickers, String sourceTicker, Double similarity) {
        return hit(UUID.randomUUID(), title, content, tickers, sourceTicker, similarity);
    }

    private static SearchHit hit(UUID source, String title, String content, List<String> tickers, String sourceTicker) {
        return hit(source, title, content, tickers, sourceTicker, null);
    }

    private static SearchHit hit(UUID source, String title, String content, List<String> tickers, String sourceTicker, Double similarity) {
        return new SearchHit(UUID.randomUUID(), source, KnowledgeSourceType.DOCUMENT, UUID.randomUUID(), title, "SSI", null, null, 1, 1,
                null, 0, content, tickers, sourceTicker, null, null, null, similarity, 0, EnumSet.noneOf(MatchType.class));
    }
}
