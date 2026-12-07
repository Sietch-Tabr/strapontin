/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.core.ConcertFusionne;
import fr.strapontin.core.Normalisation;
import fr.strapontin.core.ObservationFusionnee;
import fr.strapontin.core.PositionLieu;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Concert prêt pour l'upsert : le concert gardé du dédoublonnage et ses champs
 * résolus (noms normalisés, date et heure typées, salle et artiste du
 * référentiel, null tant que non résolus) ; champs bruts accessibles.
 * @since 2.0.0
 * @author Kwaite
 */
public record ValeurConcert(
    ConcertFusionne fusionne,
    String artisteNorm,
    LocalDate date,
    LocalTime heure,
    String salleNorm,
    UUID salleId,
    UUID artisteId) {

  /** Valide la présence du concert fusionné. */
  public ValeurConcert {
    Objects.requireNonNull(fusionne, "fusionne");
  }

  /**
   * @return le concert brut gardé
   */
  public ConcertBrut brut() {
    return fusionne.concert();
  }

  /**
   * @return les observations d'autres billetteries que le dédoublonnage a absorbées
   */
  public List<ObservationFusionnee> observationsAbsorbees() {
    return fusionne.observationsAbsorbees();
  }

  /**
   * @param autre valeur écartée au profit de celle-ci
   * @return cette valeur, avec en plus les observations que l'autre avait absorbées
   */
  public ValeurConcert avecObservationsDe(final ValeurConcert autre) {
    Objects.requireNonNull(autre, "autre");
    return new ValeurConcert(
        fusionne.avecObservationsDe(autre.fusionne),
        artisteNorm,
        date,
        heure,
        salleNorm,
        salleId,
        artisteId);
  }

  /**
   * @param fusionne concert issu du dédoublonnage
   * @return les valeurs initiales du concert, avant toute résolution
   */
  public static ValeurConcert depuis(final ConcertFusionne fusionne) {
    Objects.requireNonNull(fusionne, "fusionne");
    final ConcertBrut concert = fusionne.concert();
    return new ValeurConcert(
        fusionne,
        Normalisation.normaliserTexte(concert.artiste()),
        LocalDate.parse(concert.date()),
        concert.heure() != null ? LocalTime.parse(concert.heure()) : null,
        Normalisation.normaliserTexte(concert.salle()),
        null,
        null);
  }

  /**
   * @return nom d'artiste publié
   */
  public String artiste() {
    return brut().artiste();
  }

  /**
   * @return nom de salle publié
   */
  public String salle() {
    return brut().salle();
  }

  /**
   * @return nom de salle tel que la source du concert le publie
   */
  public String sallePubliee() {
    return brut().sallePubliee();
  }

  /**
   * @return ville publiée, peut être null
   */
  public String ville() {
    return brut().ville();
  }

  /**
   * @return département publié, peut être null
   */
  public String dept() {
    return brut().dept();
  }

  /**
   * @return fiche de l'événement, peut être null
   */
  public String url() {
    return brut().url();
  }

  /**
   * @return source du concert
   */
  public String source() {
    return brut().source();
  }

  /**
   * @return classification, peut être null
   */
  public String classification() {
    return brut().classification();
  }

  /**
   * @return genre, peut être null
   */
  public String genre() {
    return brut().genre();
  }

  /**
   * @return sous-genre, peut être null
   */
  public String sousGenre() {
    return brut().sousGenre();
  }

  /**
   * @return statut de vente, peut être null
   */
  public String statut() {
    return brut().statut();
  }

  /**
   * @return début de prévente, peut être null
   */
  public String presaleDebut() {
    return brut().presaleDebut();
  }

  /**
   * @return nom de la prévente, peut être null
   */
  public String presaleNom() {
    return brut().presaleNom();
  }

  /**
   * @return vrai si la date est celle du premier jour d'un pass de plusieurs jours
   */
  public boolean dateAConfirmer() {
    return brut().dateAConfirmer();
  }

  /**
   * @return identifiant préfixé du lieu chez la source, peut être null
   */
  public String salleSourceId() {
    return brut().salleSourceId();
  }

  /**
   * @return identifiant préfixé de l'artiste chez la source, peut être null
   */
  public String artisteSourceId() {
    return brut().artisteSourceId();
  }

  /**
   * @return position publiée du lieu
   */
  public PositionLieu position() {
    return brut().position();
  }

  /**
   * Retourne un nouveau concert avec le {@code salleNorm} remplacé.
   *
   * @param nouvelleSalleNorm nouveau nom de salle normalisé
   * @return nouveau record avec le champ modifié
   */
  public ValeurConcert avecSalleNorm(final String nouvelleSalleNorm) {
    return new ValeurConcert(
        fusionne, artisteNorm, date, heure, nouvelleSalleNorm, salleId, artisteId);
  }

  /**
   * Retourne un nouveau concert avec le {@code salleId} remplacé.
   *
   * @param nouvelleSalleId nouveau UUID de salle
   * @return nouveau record avec le champ modifié
   */
  public ValeurConcert avecSalleId(final UUID nouvelleSalleId) {
    return new ValeurConcert(
        fusionne, artisteNorm, date, heure, salleNorm, nouvelleSalleId, artisteId);
  }

  /**
   * Retourne un nouveau concert avec l'{@code artisteNorm} remplacé.
   *
   * @param nouvelArtisteNorm nouveau nom d'artiste normalisé
   * @return nouveau record avec le champ modifié
   */
  public ValeurConcert avecArtisteNorm(final String nouvelArtisteNorm) {
    return new ValeurConcert(
        fusionne, nouvelArtisteNorm, date, heure, salleNorm, salleId, artisteId);
  }

  /**
   * Retourne un nouveau concert avec l'{@code artisteId} remplacé.
   *
   * @param nouvelArtisteId nouveau UUID d'artiste
   * @return nouveau record avec le champ modifié
   */
  public ValeurConcert avecArtisteId(final UUID nouvelArtisteId) {
    return new ValeurConcert(
        fusionne, artisteNorm, date, heure, salleNorm, salleId, nouvelArtisteId);
  }

  /**
   * @return copie avec {@code salleId} et {@code artisteId} remplacés
   */
  public ValeurConcert avecUuids(final UUID nouvelleSalleId, final UUID nouvelArtisteId) {
    return new ValeurConcert(
        fusionne, artisteNorm, date, heure, salleNorm, nouvelleSalleId, nouvelArtisteId);
  }

  /**
   * @return copie avec {@code artisteNorm} et {@code artisteId} remplacés
   */
  public ValeurConcert avecArtisteNormEtId(
      final String nouvelArtisteNorm, final UUID nouvelArtisteId) {
    return new ValeurConcert(
        fusionne, nouvelArtisteNorm, date, heure, salleNorm, salleId, nouvelArtisteId);
  }
}
