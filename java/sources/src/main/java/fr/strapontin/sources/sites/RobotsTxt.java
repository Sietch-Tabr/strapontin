/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.sites;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Règles d'un {@code robots.txt} lues comme le prévoit la RFC 9309 : le groupe
 * de notre robot prime sur le générique, la règle la plus longue l'emporte
 * ({@code Allow} à égalité), {@code *} et {@code $} sont des jokers.
 * @since 3.0.6
 * @author Kwaite
 */
final class RobotsTxt {

  /** Aucune restriction (fichier absent). */
  /* package-private : valeur par défaut de ClientSiteSalle (même package). */
  static final RobotsTxt LIBRE = new RobotsTxt(List.of(), Optional.empty());

  // Un délai plus long bloquerait un cycle de lecture entier.
  private static final Duration DELAI_MAX = Duration.ofSeconds(30);

  private final List<Regle> regles;
  private final Optional<Duration> pause;

  private RobotsTxt(final List<Regle> regles, final Optional<Duration> pause) {
    this.regles = List.copyOf(regles);
    this.pause = pause;
  }

  /**
   * @param contenu texte du fichier {@code robots.txt}
   * @param agent nom du robot, sans version (ex. « strapontinbot »)
   * @return les règles applicables au robot
   */
  /* package-private : appelé par ClientSiteSalle (même package). */
  static RobotsTxt analyser(final String contenu, final String agent) {
    final LectureGroupes lecture = new LectureGroupes(agent.toLowerCase(Locale.ROOT));
    for (final String ligne : contenu.split("\\R")) {
      lecture.lire(ligne);
    }
    return lecture.resultat();
  }

  /**
   * @param chemin chemin de la page demandée (sans l'hôte), avec sa requête
   * @return {@code false} si la règle la plus précise est un {@code Disallow}
   */
  /* package-private : appelé par ClientSiteSalle (même package). */
  boolean autorise(final String chemin) {
    Regle retenue = null;
    for (final Regle regle : regles) {
      if (regle.correspond(chemin)
          && (retenue == null
              || regle.longueur() > retenue.longueur()
              || (regle.longueur() == retenue.longueur() && regle.autorise()))) {
        retenue = regle;
      }
    }
    return retenue == null || retenue.autorise();
  }

  /**
   * @return le {@code Crawl-delay} demandé, plafonné
   */
  /* package-private : appelé par ClientSiteSalle (même package). */
  Optional<Duration> delai() {
    return pause;
  }

  /** Une règle {@code Allow} ou {@code Disallow} et son motif. */
  private record Regle(boolean autorise, String motif) {

    /* package-private : membre d'un enregistrement privé. */
    static Regle creer(final boolean autorise, final String motif) {
      return new Regle(autorise, motif);
    }

    // Parcours linéaire : une expression à jokers multiples revient en arrière sans fin.
    /* package-private : membre d'un enregistrement privé. */
    boolean correspond(final String chemin) {
      final boolean ancre = motif.endsWith("$");
      final String[] morceaux =
          (ancre ? motif.substring(0, motif.length() - 1) : motif).split("\\*", -1);
      if (!chemin.startsWith(morceaux[0])) {
        return false;
      }
      int position = morceaux[0].length();
      final int dernier = morceaux.length - 1;
      for (int i = 1; i < dernier; i++) {
        final int trouve = chemin.indexOf(morceaux[i], position);
        if (trouve < 0) {
          return false;
        }
        position = trouve + morceaux[i].length();
      }
      if (dernier == 0) {
        return !ancre || position == chemin.length();
      }
      return ancre
          ? chemin.length() - morceaux[dernier].length() >= position
              && chemin.endsWith(morceaux[dernier])
          : chemin.indexOf(morceaux[dernier], position) >= 0;
    }

    /* package-private : membre d'un enregistrement privé. */
    int longueur() {
      return motif.length();
    }
  }

  /** Lecture ligne à ligne : les agents d'un groupe, puis ses règles. */
  private static final class LectureGroupes {
    private static final String AGENT_GENERIQUE = "*";
    private static final String DIRECTIVE_AGENT = "user-agent";
    private static final String DIRECTIVE_INTERDIT = "disallow";
    private static final String DIRECTIVE_AUTORISE = "allow";
    private static final String DIRECTIVE_DELAI = "crawl-delay";

    private final String agent;
    private final List<Regle> generiques = new ArrayList<>();
    private final List<Regle> specifiques = new ArrayList<>();
    private Optional<Duration> delaiGenerique = Optional.empty();
    private Optional<Duration> delaiSpecifique = Optional.empty();
    private boolean groupeSpecifiqueVu;
    private final List<String> agentsDuGroupe = new ArrayList<>();
    private boolean regleVueDansLeGroupe;

    private LectureGroupes(final String agent) {
      this.agent = agent;
    }

    private void lire(final String ligneBrute) {
      final String ligne = ligneBrute.replaceFirst("#.*$", "").strip();
      final int deuxPoints = ligne.indexOf(':');
      if (deuxPoints < 0) {
        return;
      }
      final String cle = ligne.substring(0, deuxPoints).strip().toLowerCase(Locale.ROOT);
      final String valeur = ligne.substring(deuxPoints + 1).strip();
      switch (cle) {
        case DIRECTIVE_AGENT -> ouvrirAgent(valeur);
        case DIRECTIVE_INTERDIT -> ajouter(false, valeur);
        case DIRECTIVE_AUTORISE -> ajouter(true, valeur);
        case DIRECTIVE_DELAI -> retenirDelai(valeur);
        default -> {
          // Sitemap et directives inconnues : sans effet sur l'accès.
        }
      }
    }

    // Un nouvel agent après des règles ouvre un nouveau groupe.
    private void ouvrirAgent(final String valeur) {
      if (regleVueDansLeGroupe) {
        agentsDuGroupe.clear();
        regleVueDansLeGroupe = false;
      }
      final String nom = valeur.toLowerCase(Locale.ROOT);
      agentsDuGroupe.add(nom);
      if (nom.equals(agent)) {
        groupeSpecifiqueVu = true;
      }
    }

    private void ajouter(final boolean autorise, final String motif) {
      regleVueDansLeGroupe = true;
      if (motif.isEmpty()) {
        return;
      }
      if (agentsDuGroupe.contains(agent)) {
        specifiques.add(Regle.creer(autorise, motif));
      } else if (agentsDuGroupe.contains(AGENT_GENERIQUE)) {
        generiques.add(Regle.creer(autorise, motif));
      }
    }

    private void retenirDelai(final String valeur) {
      regleVueDansLeGroupe = true;
      final Optional<Duration> delai = lireDelai(valeur);
      if (agentsDuGroupe.contains(agent)) {
        delaiSpecifique = delai;
      } else if (agentsDuGroupe.contains(AGENT_GENERIQUE)) {
        delaiGenerique = delai;
      }
    }

    private static Optional<Duration> lireDelai(final String valeur) {
      try {
        final double secondes = Double.parseDouble(valeur);
        if (secondes <= 0 || Double.isNaN(secondes)) {
          return Optional.empty();
        }
        final Duration demande = Duration.ofMillis((long) Math.min(secondes * 1000, 1e9));
        return Optional.of(demande.compareTo(DELAI_MAX) > 0 ? DELAI_MAX : demande);
      } catch (NumberFormatException _) {
        return Optional.empty();
      }
    }

    private RobotsTxt resultat() {
      return groupeSpecifiqueVu
          ? new RobotsTxt(specifiques, delaiSpecifique)
          : new RobotsTxt(generiques, delaiGenerique);
    }
  }
}
