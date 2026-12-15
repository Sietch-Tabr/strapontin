/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Garde-fou de rédaction des emails des modules web et worker, lu sur les
 * sources : un nouveau sujet, bouton ou pied de page hors règle fait échouer
 * ce test.
 */
class ReglesRedactionEmailsTest {

  private static final List<Path> DOSSIERS =
      List.of(
          Path.of("src/main/java/fr/strapontin/web/email"),
          Path.of("../worker/src/main/java/fr/strapontin/worker/notification"));

  // Libellé d'un bouton ou d'un lien d'action : texte suivi d'une flèche.
  private static final Pattern LIBELLE_ACTION = Pattern.compile("([A-ZÉ][^\"<>\\n]*?) →");
  private static final List<String> LIENS_NOMINAUX = List.of("Billets");
  private static final Pattern INFINITIF = Pattern.compile("(?i)^[\\p{L}]+(er|ir|re)$");

  private static List<Path> sources() throws IOException {
    final List<Path> fichiers = new ArrayList<>();
    for (final Path dossier : DOSSIERS) {
      try (Stream<Path> flux = Files.list(dossier)) {
        flux.filter(p -> p.toString().endsWith(".java")).forEach(fichiers::add);
      }
    }
    return fichiers;
  }

  private static boolean estCodeUtilisateur(final String ligne) {
    final String nette = ligne.strip();
    return !nette.startsWith("*")
        && !nette.startsWith("/")
        && !ligne.contains("LOG.")
        && !ligne.contains("emailHash")
        && !ligne.contains("@SuppressWarnings");
  }

  @Test
  void sources_dossiersDEmails_sontTrouvees() throws IOException {
    assertTrue(sources().size() > 10, "dossiers d'emails introuvables : " + DOSSIERS);
  }

  @Test
  void sujets_codeSource_aucunPrefixeStrapontinAvecTiretCadratin() throws IOException {
    final List<String> ecarts = new ArrayList<>();
    for (final Path source : sources()) {
      for (final String ligne : Files.readAllLines(source)) {
        if (ligne.contains("\"Strapontin —")) {
          ecarts.add(source.getFileName() + " : " + ligne.strip());
        }
      }
    }
    assertEquals(List.of(), ecarts, "sujet préfixé par « Strapontin — »");
  }

  @Test
  void sujets_codeSource_leNomDeLApplicationNEstJamaisUnComplement() throws IOException {
    final Pattern complement =
        Pattern.compile(
            "\"(Votre|Vos|Vous|Confirmez|Réinitialisation|Nouvelle|Échecs)[^\".]*\\bStrapontin\\b[^\".]*\"");
    final List<String> ecarts = new ArrayList<>();
    for (final Path source : sources()) {
      for (final String ligne : Files.readAllLines(source)) {
        if (estCodeUtilisateur(ligne) && complement.matcher(ligne).find()) {
          ecarts.add(source.getFileName() + " : " + ligne.strip());
        }
      }
    }
    assertEquals(List.of(), ecarts, "« Strapontin » en complément dans un sujet");
  }

  @Test
  void boutons_codeSource_tousDesVerbesALInfinitif() throws IOException {
    final List<String> ecarts = new ArrayList<>();
    int controles = 0;
    for (final Path source : sources()) {
      final String contenu = Files.readString(source);
      final Matcher m = LIBELLE_ACTION.matcher(contenu);
      while (m.find()) {
        final String libelle = m.group(1).strip();
        if (LIENS_NOMINAUX.contains(libelle)) {
          continue;
        }
        controles++;
        final String[] mots = libelle.split("\\s+");
        final String verbe = mots[0].equals("Me") && mots.length > 1 ? mots[1] : mots[0];
        if (!INFINITIF.matcher(verbe).matches()) {
          ecarts.add(source.getFileName() + " : " + libelle);
        }
      }
    }
    assertTrue(controles >= 8, "trop peu de boutons contrôlés : " + controles);
    assertEquals(List.of(), ecarts, "bouton qui ne commence pas par un verbe à l'infinitif");
  }

  @Test
  void piedDePage_codeSource_toujoursGererMesPreferencesVersParametres() throws IOException {
    final List<String> ecarts = new ArrayList<>();
    for (final Path source : sources()) {
      for (final String ligne : Files.readAllLines(source)) {
        if (ligne.contains(">Vos données<") || ligne.contains("/aide\"")) {
          ecarts.add(source.getFileName() + " : " + ligne.strip());
        }
      }
    }
    assertEquals(List.of(), ecarts, "pied de page autre que « Gérer mes préférences »");
  }

  @Test
  void texte_codeSource_aucunSigle2FaCoteUtilisateur() throws IOException {
    final List<String> ecarts = new ArrayList<>();
    for (final Path source : sources()) {
      for (final String ligne : Files.readAllLines(source)) {
        if (estCodeUtilisateur(ligne) && ligne.contains("2FA")) {
          ecarts.add(source.getFileName() + " : " + ligne.strip());
        }
      }
    }
    assertEquals(List.of(), ecarts, "« 2FA » dans un texte d'email");
  }
}
