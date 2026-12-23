/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Appels à des tiers différés hors de la transaction.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class ApresCommitTest {

  @Test
  void executer_horsTransaction_immediat() {
    final AtomicReference<Thread> fil = new AtomicReference<>();

    ApresCommit.executer(() -> fil.set(Thread.currentThread()));

    assertTrue(fil.get() == Thread.currentThread());
  }

  @Test
  void executer_enTransaction_apresCommitSurUnAutreFil() throws InterruptedException {
    final AtomicReference<Thread> fil = new AtomicReference<>();
    final CountDownLatch fait = new CountDownLatch(1);
    TransactionSynchronizationManager.initSynchronization();
    try {
      ApresCommit.executer(() -> {
        fil.set(Thread.currentThread());
        fait.countDown();
      });
      assertFalse(fait.await(50, TimeUnit.MILLISECONDS));
      TransactionSynchronizationManager.getSynchronizations()
          .forEach(TransactionSynchronization::afterCommit);
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }

    assertTrue(fait.await(5, TimeUnit.SECONDS));
    assertNotEquals(Thread.currentThread(), fil.get());
  }
}
