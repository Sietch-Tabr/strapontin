/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import java.util.Objects;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Appels à des tiers différés après la transaction, hors du fil qui tient sa connexion :
 * un service lent n'épuise pas le pool.
 *
 * @since 3.2.7
 * @author Kwaite
 */
public final class ApresCommit {

  private ApresCommit() {}

  /**
   * @param action exécutée sur un fil à part après validation de la transaction en cours,
   *     immédiatement hors transaction
   */
  public static void executer(final Runnable action) {
    Objects.requireNonNull(action, "action");
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      action.run();
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            Thread.ofVirtual().start(action);
          }
        });
  }
}
