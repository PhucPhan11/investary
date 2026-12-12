package com.investary.knowledge.embedding;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.investary.knowledge.AiConcurrencyLimits;
import com.investary.knowledge.KnowledgeProperties;
import com.investary.knowledge.usage.AiOperation;
import com.investary.knowledge.usage.AiPurpose;
import com.investary.knowledge.usage.AiUsageService;

/**
 * Provider-neutral embedding access. The concrete model comes from Spring AI auto-configuration
 * ({@code spring.ai.model.embedding}); when none is configured {@link #isAvailable()} is false and
 * indexing waits instead of failing.
 * <p>
 * Texts are sent in batches. Transient failures (timeouts, rate limits, connection errors) are retried
 * a bounded number of times with exponential backoff; the indexing job adds its own, slower retry on top.
 * Every vector is checked against the configured dimension so a model change can never store vectors
 * of a different size under the current index version.
 * <p>
 * Query embeddings ({@link #embedQuery}) serve a waiting user: they are not retried, and after a provider failure they
 * are refused at once for {@code investary.knowledge.embedding.down-backoff} so search can fall back to lexical-only
 * without waiting for a provider that is down. Indexing never consults that back-off.
 */
@Service
public class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);

    private final ObjectProvider<EmbeddingModel> models;
    private final KnowledgeProperties.Embedding settings;
    private final Sleeper sleeper;
    private final AiConcurrencyLimits limits;
    private final AiUsageService usage;
    private final long downBackoffNanos;
    private final LongSupplier nanoTime;

    /** {@code nanoTime()} before which query embeddings are refused; 0 when the provider is not known to be down. */
    private volatile long queriesSuspendedUntil;

    @Autowired
    public EmbeddingService(ObjectProvider<EmbeddingModel> models, KnowledgeProperties properties, AiConcurrencyLimits limits,
                            AiUsageService usage,
                            @Value("${investary.knowledge.embedding.down-backoff:" + DEFAULT_DOWN_BACKOFF + "}") Duration downBackoff) {
        this(models, properties.embedding(), Thread::sleep, limits, usage, downBackoff, System::nanoTime);
    }

    static final String DEFAULT_DOWN_BACKOFF = "30s";

    EmbeddingService(ObjectProvider<EmbeddingModel> models, KnowledgeProperties.Embedding settings, Sleeper sleeper) {
        this(models, settings, sleeper, AiConcurrencyLimits.unlimited(), null, Duration.ofSeconds(30),
                System::nanoTime);
    }

    EmbeddingService(ObjectProvider<EmbeddingModel> models, KnowledgeProperties.Embedding settings, Sleeper sleeper,
                     AiConcurrencyLimits limits, AiUsageService usage, Duration downBackoff, LongSupplier nanoTime) {
        this.models = models;
        this.settings = settings;
        this.sleeper = sleeper;
        this.limits = limits;
        this.usage = usage;
        this.downBackoffNanos = downBackoff.toNanos();
        this.nanoTime = nanoTime;
    }

    public boolean isAvailable() {
        return models.getIfAvailable() != null;
    }

    public String modelId() {
        return settings.modelId();
    }

    public int dimensions() {
        return settings.dimensions();
    }

    /**
     * Embeds a search query: one attempt, no retry. Within the back-off after a provider failure it throws
     * {@link EmbeddingException} immediately, without calling the provider.
     */
    public float[] embedQuery(String text) {
        long until = queriesSuspendedUntil;
        if (until != 0 && nanoTime.getAsLong() - until < 0) {
            throw new EmbeddingException("The embedding provider failed recently; query embeddings are paused", null);
        }
        return embed(List.of(text), AiPurpose.SEARCH).getFirst();
    }

    /** True while query embeddings are paused after a provider failure. */
    public boolean queriesSuspended() {
        long until = queriesSuspendedUntil;
        return until != 0 && nanoTime.getAsLong() - until < 0;
    }

    /** Embeds texts for indexing. */
    public List<float[]> embed(List<String> texts) {
        return embed(texts, AiPurpose.INDEXING);
    }

    private List<float[]> embed(List<String> texts, AiPurpose purpose) {
        EmbeddingModel model = models.getIfAvailable();
        if (model == null) {
            throw new EmbeddingUnavailableException();
        }
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += settings.batchSize()) {
            List<String> batch = texts.subList(start, Math.min(texts.size(), start + settings.batchSize()));
            List<float[]> result = embedBatch(model, batch, purpose);
            if (result.size() != batch.size()) {
                throw new EmbeddingException("The embedding provider returned " + result.size() + " vectors for " + batch.size() + " texts", null);
            }
            for (float[] vector : result) {
                if (vector.length != settings.dimensions()) {
                    throw new EmbeddingDimensionMismatchException(settings.modelId(), settings.dimensions(), vector.length);
                }
            }
            vectors.addAll(result);
        }
        return vectors;
    }

    private List<float[]> embedBatch(EmbeddingModel model, List<String> batch, AiPurpose purpose) {
        int maxRetries = purpose == AiPurpose.SEARCH ? 0 : settings.maxRetries();
        int attempt = 0;
        while (true) {
            try {
                List<float[]> vectors = limitedEmbed(model, batch, purpose);
                queriesSuspendedUntil = 0;
                return vectors;
            } catch (NonTransientAiException | IllegalArgumentException e) {
                throw new EmbeddingException("The embedding provider rejected the request: " + e.getMessage(), e, true);
            } catch (RuntimeException e) {
                if (attempt >= maxRetries) {
                    // Transient failure (timeout, connection): pause query embeddings so searches do not wait on it.
                    queriesSuspendedUntil = nanoTime.getAsLong() + downBackoffNanos;
                    throw new EmbeddingException("The embedding provider failed: " + e.getMessage(), e);
                }
                long delay = settings.retryBackoff().toMillis() * (1L << attempt);
                attempt++;
                log.warn("Embedding batch failed, retrying attempt={}/{} in {}ms: {}", attempt, settings.maxRetries(), delay, e.toString());
                try {
                    sleeper.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new EmbeddingException("Interrupted while waiting to retry", interrupted);
                }
            }
        }
    }

    private List<float[]> limitedEmbed(EmbeddingModel model, List<String> batch, AiPurpose purpose) {
        try {
            limits.acquireEmbedding();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EmbeddingException("Interrupted while waiting for an embedding slot", e);
        }
        boolean success = false;
        try {
            List<float[]> vectors = model.embed(batch);
            success = true;
            return vectors;
        } finally {
            limits.releaseEmbedding();
            if (usage != null) {
                usage.record(AiOperation.EMBEDDING, purpose, settings.modelId(), success, null, null);
            }
        }
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }
}
