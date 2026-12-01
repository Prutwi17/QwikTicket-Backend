package com.prutwi.qwikticket.common;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Runs work only after the surrounding transaction has actually committed.
 *
 * <p>Publishing a WebSocket event from inside a transaction would announce a seat change
 * that a later rollback could undo. This makes every push strictly "after the fact".
 */
public final class AfterCommit {

    private AfterCommit() {
    }

    public static void run(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    safely(action);
                }
            });
        } else {
            safely(action);
        }
    }

    private static void safely(Runnable action) {
        try {
            action.run();
        } catch (Exception ignored) {
            // Notifications are advisory; a broken broker must never break a booking.
        }
    }
}
