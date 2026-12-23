package com.tripthread.domain.trip.service;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

class TripDepartureCoordinatorTest {

    private static final long TRIP_ID = 17L;
    private static final long LAST_MEMBER_ID = 7L;

    private final TripDepartureCoordinator coordinator = new TripDepartureCoordinator(new TestTransactionManager());

    @Test
    void acceptanceRetriesAfterAWaitingLastDepartureCompletes() throws Exception {
        CountDownLatch acceptanceStarted = new CountDownLatch(1);
        CountDownLatch departureRegistered = new CountDownLatch(1);
        CountDownLatch departureChecked = new CountDownLatch(1);
        CountDownLatch releaseDeparture = new CountDownLatch(1);
        AtomicInteger attempts = new AtomicInteger();
        AtomicBoolean departed = new AtomicBoolean();

        try (var executor = Executors.newFixedThreadPool(2)) {
            try {
                var acceptance = executor.submit(() -> coordinator.executeAcceptance(() -> {
                    if (attempts.incrementAndGet() == 1) {
                        acceptanceStarted.countDown();
                        await(departureRegistered);
                        coordinator.confirmAcceptance(TRIP_ID, () -> {
                            departureChecked.countDown();
                            return LAST_MEMBER_ID;
                        });
                    }
                    return departed.get();
                }));

                await(acceptanceStarted);
                var departure = executor.submit(() -> coordinator.executeDeparture(TRIP_ID, LAST_MEMBER_ID, () -> {
                    departureRegistered.countDown();
                    await(releaseDeparture);
                    departed.set(true);
                }));

                await(departureChecked);
                assertThat(acceptance.isDone()).isFalse();
                releaseDeparture.countDown();
                departure.get(5, SECONDS);
                assertThat(acceptance.get(5, SECONDS)).isTrue();
                assertThat(attempts).hasValue(2);
            } finally {
                releaseDeparture.countDown();
                departureRegistered.countDown();
            }
        }
    }

    @Test
    void unprivilegedDepartureDoesNotBlockAcceptance() throws Exception {
        CountDownLatch departureRegistered = new CountDownLatch(1);
        CountDownLatch releaseDeparture = new CountDownLatch(1);

        try (var executor = Executors.newSingleThreadExecutor()) {
            try {
                var departure = executor.submit(() -> coordinator.executeDeparture(TRIP_ID, 42L, () -> {
                    departureRegistered.countDown();
                    await(releaseDeparture);
                }));
                await(departureRegistered);

                boolean accepted = coordinator.executeAcceptance(() -> {
                    coordinator.confirmAcceptance(TRIP_ID, () -> LAST_MEMBER_ID);
                    return true;
                });

                assertThat(accepted).isTrue();
                assertThat(departure.isDone()).isFalse();
            } finally {
                releaseDeparture.countDown();
            }
        }
    }

    @Test
    void aDepartureRegisteredAfterConfirmationRunsAfterAcceptanceCommits() throws Exception {
        CountDownLatch acceptanceConfirmed = new CountDownLatch(1);
        CountDownLatch departureStarted = new CountDownLatch(1);
        CountDownLatch releaseAcceptance = new CountDownLatch(1);
        AtomicBoolean accepted = new AtomicBoolean();

        try (var executor = Executors.newFixedThreadPool(2)) {
            try {
                var acceptance = executor.submit(() -> coordinator.executeAcceptance(() -> {
                    coordinator.confirmAcceptance(TRIP_ID, () -> LAST_MEMBER_ID);
                    acceptanceConfirmed.countDown();
                    await(releaseAcceptance);
                    accepted.set(true);
                    return true;
                }));
                await(acceptanceConfirmed);

                var departure = executor.submit(() -> {
                    departureStarted.countDown();
                    coordinator.executeDeparture(TRIP_ID, LAST_MEMBER_ID, () -> assertThat(accepted).isTrue());
                });
                await(departureStarted);
                releaseAcceptance.countDown();

                assertThat(acceptance.get(5, SECONDS)).isTrue();
                departure.get(5, SECONDS);
            } finally {
                releaseAcceptance.countDown();
            }
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(5, SECONDS)).isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }

    private static final class TestTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
