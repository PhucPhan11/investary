package com.investary.knowledge.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;

import com.investary.intelligence.IntelligenceTestData;
import com.investary.knowledge.AiConcurrencyLimits;
import com.investary.knowledge.AiExceptions.AiNotConfiguredException;
import com.investary.knowledge.AiExceptions.AiProviderException;
import com.investary.knowledge.AiExceptions.AiTimeoutException;
import com.investary.knowledge.usage.AiOperation;
import com.investary.knowledge.usage.AiPurpose;
import com.investary.knowledge.usage.AiUsageService;

import tools.jackson.databind.json.JsonMapper;

class ChatGatewayTest {

    private static final Prompt PROMPT = new Prompt("Tóm tắt nguồn S1.");

    private final ChatModel model = mock(ChatModel.class);
    private final AiUsageService usage = mock(AiUsageService.class);

    private ChatGateway gateway(ChatModel chat, Duration timeout, AiConcurrencyLimits limits) {
        return new ChatGateway(IntelligenceTestData.provider(chat), timeout, limits, usage, AiPurpose.BRIEF, "test-model");
    }

    @Test
    void withoutAModelNothingIsCalledOrRecorded() {
        try (ChatGateway gateway = gateway(null, Duration.ofSeconds(1), AiConcurrencyLimits.unlimited())) {
            assertThat(gateway.isAvailable()).isFalse();
            assertThatThrownBy(() -> gateway.call(PROMPT)).isInstanceOf(AiNotConfiguredException.class);
        }
        verifyNoInteractions(usage);
    }

    @Test
    void recordsTheProviderReportedTokensOfASuccessfulCall() {
        when(model.call(any(Prompt.class))).thenReturn(response("Lợi nhuận tăng [S1].", new DefaultUsage(120, 30)));

        try (ChatGateway gateway = gateway(model, Duration.ofSeconds(5), AiConcurrencyLimits.unlimited())) {
            ChatGateway.Reply reply = gateway.callWithUsage(PROMPT);

            assertThat(gateway.isAvailable()).isTrue();
            assertThat(reply.text()).isEqualTo("Lợi nhuận tăng [S1].");
            assertThat(reply.inputTokens()).isEqualTo(120);
            assertThat(reply.outputTokens()).isEqualTo(30);
        }
        verify(usage).record(AiOperation.CHAT, AiPurpose.BRIEF, "test-model", true, 120, 30);
    }

    @Test
    void missingOrZeroTokenCountsAreNeverEstimated() {
        when(model.call(any(Prompt.class))).thenReturn(response("Trả lời.", new DefaultUsage(0, null)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("Không có metadata.")))));

        try (ChatGateway gateway = gateway(model, Duration.ofSeconds(5), AiConcurrencyLimits.unlimited())) {
            ChatGateway.Reply first = gateway.callWithUsage(PROMPT);
            assertThat(first.inputTokens()).isNull();
            assertThat(first.outputTokens()).isNull();
            assertThat(gateway.call(PROMPT)).isEqualTo("Không có metadata.");
        }
        verify(usage, org.mockito.Mockito.times(2)).record(AiOperation.CHAT, AiPurpose.BRIEF, "test-model", true, null, null);
    }

    @Test
    void anEmptyAnswerIsAProviderFailure() {
        when(model.call(any(Prompt.class))).thenReturn(response("  ", new DefaultUsage(50, 1))).thenReturn(null);

        try (ChatGateway gateway = gateway(model, Duration.ofSeconds(5), AiConcurrencyLimits.unlimited())) {
            assertThatThrownBy(() -> gateway.call(PROMPT)).isInstanceOf(AiProviderException.class).hasMessageContaining("empty answer");
            assertThatThrownBy(() -> gateway.call(PROMPT)).isInstanceOf(AiProviderException.class);
        }
        verify(usage).record(AiOperation.CHAT, AiPurpose.BRIEF, "test-model", false, 50, 1);
        verify(usage).record(AiOperation.CHAT, AiPurpose.BRIEF, "test-model", false, null, null);
    }

    @Test
    void providerErrorsAreRetryableUnlessThePromptWasRejected() {
        when(model.call(any(Prompt.class))).thenThrow(new TransientAiException("overloaded"))
                .thenThrow(new NonTransientAiException("model not found"));

        try (ChatGateway gateway = gateway(model, Duration.ofSeconds(5), AiConcurrencyLimits.unlimited())) {
            assertThatThrownBy(() -> gateway.call(PROMPT)).isInstanceOfSatisfying(AiProviderException.class,
                    e -> assertThat(e.isRetryable()).isTrue());
            assertThatThrownBy(() -> gateway.call(PROMPT)).isInstanceOfSatisfying(AiProviderException.class, e -> {
                assertThat(e.isRetryable()).isFalse();
                assertThat(e.getMessage()).contains("NonTransientAiException").doesNotContain("model not found");
            });
        }
    }

    @Test
    void aSlowModelTimesOutAndReleasesItsPermit() throws InterruptedException {
        CountDownLatch never = new CountDownLatch(1);
        when(model.call(any(Prompt.class))).thenAnswer(call -> {
            never.await(5, TimeUnit.SECONDS);
            return response("late", null);
        });
        AiConcurrencyLimits limits = new AiConcurrencyLimits(1, 1);

        try (ChatGateway gateway = gateway(model, Duration.ofMillis(100), limits)) {
            assertThatThrownBy(() -> gateway.call(PROMPT)).isInstanceOf(AiTimeoutException.class);
        }
        assertThat(limits.availableChatPermits()).isEqualTo(1);
        verify(usage).record(AiOperation.CHAT, AiPurpose.BRIEF, "test-model", false, null, null);
        never.countDown();
    }

    @Test
    void noFreePermitWithinTheTimeoutIsATimeoutWithoutCallingTheModel() throws InterruptedException {
        AiConcurrencyLimits limits = new AiConcurrencyLimits(1, 1);
        assertThat(limits.acquireChat(Duration.ofSeconds(1))).isTrue();

        try (ChatGateway gateway = gateway(model, Duration.ofMillis(50), limits)) {
            assertThatThrownBy(() -> gateway.call(PROMPT)).isInstanceOf(AiTimeoutException.class);
        }
        assertThat(limits.availableChatPermits()).as("another caller's permit is not released").isZero();
        verifyNoInteractions(model, usage);
    }

    @Test
    void thinkingBlocksAndWrappingTextAreRemovedFromJsonReplies() {
        JsonMapper json = JsonMapper.builder().build();

        assertThat(ChatGateway.withoutThinking("<think>cân nhắc\nnhiều dòng</think>\n Kết luận ")).isEqualTo("Kết luận");
        assertThat(ChatGateway.jsonObject("<think>{\"draft\": 1}</think>```json\n{\"a\": {\"b\": 2}}\n```", json))
                .hasValueSatisfying(node -> assertThat(node.path("a").path("b").asInt()).isEqualTo(2));
        assertThat(ChatGateway.jsonObject("Không có JSON", json)).isEmpty();
        assertThat(ChatGateway.jsonObject("} ngược {", json)).isEmpty();
        assertThat(ChatGateway.jsonObject("{không hợp lệ}", json)).isEmpty();
    }

    private static ChatResponse response(String text, DefaultUsage tokens) {
        ChatResponseMetadata metadata = tokens == null ? ChatResponseMetadata.builder().build()
                : ChatResponseMetadata.builder().usage(tokens).build();
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))), metadata);
    }
}
