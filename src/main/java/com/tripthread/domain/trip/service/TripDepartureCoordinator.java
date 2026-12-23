package com.tripthread.domain.trip.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class TripDepartureCoordinator {

    private final ConcurrentMap<Long, TripRequests> trips = new ConcurrentHashMap<>();
    private final TransactionTemplate transaction;

    TripDepartureCoordinator(PlatformTransactionManager transactionManager) {
        transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    void executeDeparture(Long tripId, Long userId, Runnable action) {
        Runnable unregister = registerDeparture(tripId, userId);
        try {
            transaction.executeWithoutResult(status -> action.run());
        } finally {
            unregister.run();
        }
    }

    void registerDepartureInCurrentTransaction(Long tripId, Long userId) {
        Runnable unregister = registerDeparture(tripId, userId);
        try {
            afterCompletion(unregister);
        } catch (RuntimeException exception) {
            unregister.run();
            throw exception;
        }
    }

    <T> T executeAcceptance(Supplier<T> action) {
        while (true) {
            try {
                return transaction.execute(status -> action.get());
            } catch (PendingLastDeparture exception) {
                // The transaction has rolled back and released the trip row before waiting.
                exception.departureFinished.join();
            }
        }
    }

    /** Called with the trip row locked, immediately before writing an acceptance. */
    void confirmAcceptance(Long tripId, Supplier<Long> findSoleActiveMember) {
        TripRequests requests = retain(tripId);
        requests.gate.lock();
        boolean releaseAfterTransaction = false;
        try {
            if (!requests.departures.isEmpty()) {
                Long soleMemberId = findSoleActiveMember.get();
                for (Departure departure : requests.departures) {
                    if (departure.userId().equals(soleMemberId)) {
                        throw new PendingLastDeparture(departure.finished());
                    }
                }
            }

            // Keep registration and confirmation ordered until this acceptance commits or rolls back.
            afterCompletion(() -> unlockAndRelease(tripId, requests));
            releaseAfterTransaction = true;
        } finally {
            if (!releaseAfterTransaction) {
                unlockAndRelease(tripId, requests);
            }
        }
    }

    private Runnable registerDeparture(Long tripId, Long userId) {
        TripRequests requests = retain(tripId);
        Departure departure = new Departure(userId, new CompletableFuture<>());
        requests.gate.lock();
        try {
            requests.departures.add(departure);
        } finally {
            requests.gate.unlock();
        }

        return () -> {
            requests.gate.lock();
            try {
                requests.departures.remove(departure);
            } finally {
                unlockAndRelease(tripId, requests);
                departure.finished().complete(null);
            }
        };
    }

    private TripRequests retain(Long tripId) {
        return trips.compute(tripId, (id, existing) -> {
            TripRequests requests = existing == null ? new TripRequests() : existing;
            requests.references++;
            return requests;
        });
    }

    private void unlockAndRelease(Long tripId, TripRequests requests) {
        requests.gate.unlock();
        trips.computeIfPresent(tripId, (id, retained) -> --retained.references == 0 ? null : retained);
    }

    private static void afterCompletion(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                action.run();
            }
        });
    }

    private static final class TripRequests {
        private final ReentrantLock gate = new ReentrantLock();
        private final List<Departure> departures = new ArrayList<>();
        private int references;
    }

    private record Departure(Long userId, CompletableFuture<Void> finished) {
    }

    private static final class PendingLastDeparture extends RuntimeException {
        private final CompletableFuture<Void> departureFinished;

        private PendingLastDeparture(CompletableFuture<Void> departureFinished) {
            super(null, null, false, false);
            this.departureFinished = departureFinished;
        }
    }
}
