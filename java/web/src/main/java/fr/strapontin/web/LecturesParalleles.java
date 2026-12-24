/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Lectures bloquantes menées en parallèle pendant une requête : un thread
 * virtuel chacune, pour que celles d'un utilisateur n'attendent pas celles
 * des autres sur le pool commun de la JVM.
 *
 * @since 3.2.8
 * @author Kwaite
 */
public final class LecturesParalleles {

  private static final Executor EXECUTEUR = Executors.newVirtualThreadPerTaskExecutor();

  private LecturesParalleles() {
    // Classe utilitaire, pas d'instanciation.
  }

  /**
   * @param lecture lecture à mener
   * @param <T> type lu
   * @return le résultat à venir
   */
  public static <T> CompletableFuture<T> lancer(final Supplier<T> lecture) {
    return CompletableFuture.supplyAsync(lecture, EXECUTEUR);
  }
}
