/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.miseajour;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.strapontin.exploitation.Chemins;
import fr.strapontin.exploitation.EtatMiseAJour;
import fr.strapontin.exploitation.SortieCommande;
import fr.strapontin.exploitation.Verrou;
import fr.strapontin.exploitation.Version;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests de {@link MiseAJour#executer} : demande, verrou et état, sans réseau.
 *
 * @since 3.2.0
 * @author Kwaite
 */
class MiseAJourTest {

  private static final String DEMANDE =
      "{\"version\":\"3.2.0\",\"demandeur\":\"kwaite\",\"horodatage\":\"2026-11-17T10:00:00Z\"}";

  @TempDir Path dossier;

  private Chemins chemins;
  private SuiviEtat etat;
  private Installateur installateur;
  private final List<String> rapports = new ArrayList<>();
  private final Rapporteur rapporteur =
      (reussie, version, message) -> rapports.add(reussie + "|" + version + "|" + message);

  @BeforeEach
  void preparer() throws IOException {
    final Path racine = dossier.resolve("app");
    final Path var = dossier.resolve("var");
    final Path jars = Files.createDirectories(racine.resolve("application"));
    Files.createDirectories(var.resolve("etat"));
    Files.createDirectories(var.resolve("demandes"));
    VersionInstalleeTest.jar(jars.resolve("web.jar"), "3.1.5");
    chemins = new Chemins(Map.of("APP_RACINE", racine.toString(), "VAR_RACINE", var.toString()));
    etat = new SuiviEtat(chemins.etatDir(), Clock.systemUTC());
    final SourceReleases sansRelease =
        new SourceReleases() {
          @Override
          public Optional<ReleaseGithub> release(final Version version) {
            return Optional.empty();
          }

          @Override
          public Telechargement telecharger(final Asset asset, final Path destination) {
            throw new IllegalStateException("aucun téléchargement attendu");
          }
        };
    installateur =
        new Installateur(
            sansRelease,
            (fichier, identite) -> {},
            (commande, environnement) -> new SortieCommande(0, ""),
            chemins,
            "Sietch-Tabr/strapontin",
            etat);
  }

  private Path deposer(final String contenu) throws IOException {
    return Files.writeString(chemins.demandesDir().resolve("demande.json"), contenu);
  }

  private String etatLu() throws IOException {
    return Files.readString(chemins.etatDir().resolve(EtatMiseAJour.FICHIER));
  }

  @Test
  void executer_sansDemande_neFaitRien() {
    assertEquals(0, MiseAJour.executer(chemins, installateur, etat, rapporteur));
    assertFalse(Files.exists(chemins.etatDir().resolve(EtatMiseAJour.FICHIER)));
    assertTrue(rapports.isEmpty());
  }

  @Test
  void executer_installationEnEchec_ecritLEtatEtRetireLaDemande() throws IOException {
    final Path demande = deposer(DEMANDE);
    assertEquals(1, MiseAJour.executer(chemins, installateur, etat, rapporteur));
    assertFalse(Files.exists(demande));
    assertTrue(etatLu().contains("ECHEC"));
    assertTrue(etatLu().contains("Release introuvable"));
    assertFalse(Files.exists(chemins.verrouDir()));
    assertEquals(List.of("false|3.2.0|Release introuvable : v3.2.0"), rapports);
  }

  @Test
  void executer_demandeIllisible_ecritUnEchecEtLaRetire() throws IOException {
    final Path demande = deposer("pas du json");
    assertEquals(1, MiseAJour.executer(chemins, installateur, etat, rapporteur));
    assertFalse(Files.exists(demande));
    assertTrue(etatLu().contains("ECHEC"));
    assertEquals(1, rapports.size());
    assertTrue(rapports.get(0).startsWith("false|inconnue|"));
  }

  @Test
  void executer_verrouPris_ecritUnEchecEtRetireLaDemande() throws IOException {
    final Path demande = deposer(DEMANDE);
    try (Verrou _ = Verrou.prendre(chemins.verrouDir(), "backup")) {
      assertEquals(1, MiseAJour.executer(chemins, installateur, etat, rapporteur));
      assertTrue(etatLu().contains("autre opération"));
      assertEquals(1, rapports.size());
    }
    assertFalse(Files.exists(demande));
  }

  @Test
  void executer_entreeJsonNonOrdinaire_estRetiree() throws IOException {
    final Path cible = Files.writeString(dossier.resolve("cible"), "intacte");
    final Path repertoire = Files.createDirectories(chemins.demandesDir().resolve("a.json/sous"));
    final Path lien = Files.createSymbolicLink(chemins.demandesDir().resolve("b.json"), cible);

    assertEquals(0, MiseAJour.executer(chemins, installateur, etat, rapporteur));

    assertFalse(Files.exists(repertoire.getParent()));
    assertFalse(Files.isSymbolicLink(lien));
    assertTrue(Files.exists(cible));
  }

  @Test
  void differe_fabriqueEnEchec_nEchouePasALaConstruction() {
    final VerificateurProvenance provenance =
        VerificateurProvenance.differe(() -> {
          throw new ProvenanceException("TUF injoignable");
        });

    assertThrows(ProvenanceException.class, () -> provenance.verifier(dossier, null));
  }
}
