package com.tripthread.domain.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.TransactionTimedOutException;

class AiItineraryGenerationServiceTest {

    private final AiGenerationTransactions tx = mock(AiGenerationTransactions.class);
    private final ItineraryModelClient client = mock(ItineraryModelClient.class);
    private final AiItineraryGenerationService service;

    AiItineraryGenerationServiceTest() {
        var properties = new OpenAiChatProperties();
        properties.setModel("test");
        service = new AiItineraryGenerationServiceImpl(tx, client, properties);
    }

    @Test
    void interruptedCallerLeavesTimeoutWriterUninterrupted() throws Exception {
        var run = new GenerationRun(1L, 2L, null, List.of(), null, null, "test", System.nanoTime());
        when(tx.start(eq(1L), eq(2L), eq(null), eq(null), eq("test"), anyLong())).thenReturn(run);
        Thread caller = Thread.currentThread();
        when(client.generate(run)).thenAnswer(invocation -> {
            caller.interrupt();
            new CountDownLatch(1).await(3, TimeUnit.SECONDS);
            return null;
        });
        var writerInterrupted = new CompletableFuture<Boolean>();
        doAnswer(invocation -> {
            writerInterrupted.complete(Thread.currentThread().isInterrupted());
            return null;
        }).when(tx).fail(run, ErrorCode.AI_GENERATION_TIMEOUT);
        try {
            assertTimeout(service);
            assertThat(caller.isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
        assertThat(writerInterrupted.get(2, TimeUnit.SECONDS)).isFalse();
        verify(tx).fail(run, ErrorCode.AI_GENERATION_TIMEOUT);
        verify(tx, never()).complete(any(), any());
    }

    @Test
    void mapsDatabaseTimeoutsAndOnlyFinalizesACommittedCall() {
        var run = new GenerationRun(1L, 2L, null, List.of(), null, null, "test", System.nanoTime());
        when(tx.start(eq(1L), eq(2L), eq(null), eq(null), eq("test"), anyLong()))
                .thenThrow(new TransactionTimedOutException("start")).thenReturn(run);
        when(tx.complete(eq(run), any())).thenThrow(new QueryTimeoutException("save"));
        assertTimeout(service);
        verify(tx, never()).fail(any(), any());
        assertTimeout(service);
        verify(tx).fail(run, ErrorCode.AI_GENERATION_TIMEOUT);
    }

    @Test
    void failureLogExceptionPreservesOriginalApiError() {
        var run = new GenerationRun(1L, 2L, null, List.of(), null, null, "test", System.nanoTime());
        when(tx.start(eq(1L), eq(2L), eq(null), eq(null), eq("test"), anyLong())).thenReturn(run);
        when(client.generate(run)).thenThrow(new IllegalStateException("model"))
                .thenThrow(new QueryTimeoutException("tool"));
        doThrow(new IllegalStateException("private database detail")).when(tx).fail(eq(run), any());
        assertThatThrownBy(() -> service.generate(1L, 2L, null, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_GENERATION_FAILED));
        assertTimeout(service);
        verify(tx).fail(run, ErrorCode.AI_GENERATION_FAILED);
        verify(tx).fail(run, ErrorCode.AI_GENERATION_TIMEOUT);
        verify(tx, never()).complete(any(), any());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 500})
    @Timeout(5)
    void blockedFailureLogCannotExtendDeadlineAndStillFinishes(int remainingMillis) throws Exception {
        long start = System.nanoTime() - GenerationRun.TIMEOUT.minusMillis(remainingMillis).toNanos();
        var run = new GenerationRun(1L, 2L, null, List.of(), null, null, "test", start);
        when(tx.start(eq(1L), eq(2L), eq(null), eq(null), eq("test"), anyLong())).thenReturn(run);
        when(client.generate(run)).thenThrow(new QueryTimeoutException("tool"));
        var release = new CountDownLatch(1);
        var finished = new CompletableFuture<Boolean>();
        doAnswer(invocation -> {
            finished.complete(release.await(3, TimeUnit.SECONDS));
            return null;
        }).when(tx).fail(run, ErrorCode.AI_GENERATION_TIMEOUT);
        var request = CompletableFuture.runAsync(() -> assertTimeout(service));
        try {
            request.get(1, TimeUnit.SECONDS);
            assertThat(finished).isNotDone();
        } finally {
            release.countDown();
        }
        assertThat(finished.get(2, TimeUnit.SECONDS)).isTrue();
        if (remainingMillis == 0) {
            verify(client, never()).generate(any());
        }
        verify(tx, never()).complete(any(), any());
    }

    private void assertTimeout(AiItineraryGenerationService service) {
        assertThatThrownBy(() -> service.generate(1L, 2L, null, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_GENERATION_TIMEOUT));
    }

    @Test
    @Timeout(5)
    void timeoutCoversTheWholeCallEvenWhenWorkerIgnoresCancellation() throws Exception {
        var release = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        when(client.generate(any())).thenAnswer(invocation -> {
            try {
                release.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                release.await(3, TimeUnit.SECONDS);
            } finally {
                finished.countDown();
            }
            return null;
        });
        assertThat(GenerationRun.TIMEOUT).isEqualTo(Duration.ofSeconds(30));
        long start = System.nanoTime() - Duration.ofMillis(29500).toNanos();
        var run = new GenerationRun(1L, 2L, null, List.of(), null, null, "test", start);
        when(tx.start(eq(1L), eq(2L), eq(null), eq(null), eq("test"), anyLong())).thenReturn(run);
        try {
            assertTimeout(service);
            verify(tx).fail(run, ErrorCode.AI_GENERATION_TIMEOUT);
        } finally {
            release.countDown();
        }
        assertThat(finished.await(2, TimeUnit.SECONDS)).isTrue();
        verify(tx, never()).complete(any(), any());
    }
}
