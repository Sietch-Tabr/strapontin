/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Fiche concernée par un signalement, telle que l'administrateur la compare.
 * @param heure {@code null} si elle n'est pas publiée
 * @param derniereLecture dernière fois qu'une billetterie l'a renvoyée
 * @param nonRenvoyee {@code true} si sa billetterie ne la renvoie plus
 * @since 3.2.9
 * @author Kwaite
 */
public record FicheSignalee(
    UUID id,
    String artiste,
    LocalDate date,
    LocalTime heure,
    String salle,
    String ville,
    Instant derniereLecture,
    int absences,
    boolean nonRenvoyee,
    List<Lien> liens) {

  /** Copie la liste : l'appelant garde la sienne. */
  public FicheSignalee {
    liens = List.copyOf(liens);
  }

  /** Page d'une billetterie. */
  public record Lien(String source, String url) {}
}
