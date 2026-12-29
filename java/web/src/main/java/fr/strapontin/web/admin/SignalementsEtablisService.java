/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Signalements portés par une colonne de la salle ou de l'artiste, et non par
 * {@code signalements_matching} ; leur décision y est consignée comme les
 * autres, donc consultable et annulable.
 * @since 3.2.9
 * @author Kwaite
 */
@Service
public class SignalementsEtablisService {

  private static final String CLE_ID = "id";
  private static final String ENTITE_SALLE = "salle";

  private final NamedParameterJdbcTemplate jdbc;
  private final DecisionsSignalement decisions;
  private final ReferentielArtistesService artistes;

  /* package-private : instancié par Spring et les tests du package. */
  SignalementsEtablisService(
      final NamedParameterJdbcTemplate jdbc,
      final DecisionsSignalement decisions,
      final ReferentielArtistesService artistes) {
    this.jdbc = jdbc;
    this.decisions = decisions;
    this.artistes = artistes;
  }

  /**
   * Marque les sources internes actuellement signalées d'une salle comme
   * légitimes (nom d'usage, sigle officiel du même lieu) : plus jamais
   * re-signalées tant que leur identifiant ne change pas.
   * @param salleId salle signalée
   * @return {@code true} si un signalement de contamination actif a été levé
   */
  @Transactional
  public boolean accepterContamination(final UUID salleId) {
    Objects.requireNonNull(salleId);
    final List<String> signatures =
        jdbc.queryForList(
            "SELECT contamination_signalee FROM salles"
                + " WHERE id = :id AND contamination_signalee IS NOT NULL",
            Map.of(CLE_ID, salleId),
            String.class);
    if (signatures.isEmpty()) {
      return false;
    }
    // Nom du lieu sans préfixe ni code postal : formes historique et qualifiée.
    final List<String> noms = Arrays.asList(signatures.getFirst().split("\\|"));
    jdbc.update(
        "UPDATE salle_sources SET contamination_acceptee_le = now()"
            + " WHERE salle_id = :id AND identifiant_externe LIKE 'internal:%'"
            + " AND split_part(substring(identifiant_externe FROM 10), '@', 1) IN (:noms)",
        Map.of(CLE_ID, salleId, "noms", noms));
    jdbc.update(
        "UPDATE salles SET contamination_signalee = NULL WHERE id = :id", Map.of(CLE_ID, salleId));
    consigner(
        "contamination_salle",
        ENTITE_SALLE,
        salleId,
        "Faux positif : " + String.join(", ", noms),
        Map.of("contaminee", salleId.toString(), "contamination", signatures.getFirst()));
    return true;
  }

  /**
   * Déclare distinctes deux salles signalées comme doublon potentiel : la
   * paire n'est plus jamais re-signalée.
   * @param salleId salle portant le signalement
   * @return {@code true} si un signalement de doublon actif a été levé
   */
  @Transactional
  public boolean declarerSallesDistinctes(final UUID salleId) {
    Objects.requireNonNull(salleId);
    final List<UUID> partenaires =
        jdbc.queryForList(
            "SELECT doublon_signale FROM salles WHERE id = :id AND doublon_signale IS NOT NULL",
            Map.of(CLE_ID, salleId),
            UUID.class);
    if (partenaires.isEmpty()) {
      return false;
    }
    final String salle = salleId.toString();
    final String partenaire = partenaires.getFirst().toString();
    // Ordre textuel, celui de PostgreSQL sur uuid (CHECK salle_a < salle_b).
    final boolean ordre = salle.compareTo(partenaire) < 0;
    final String premiere = ordre ? salle : partenaire;
    final String seconde = ordre ? partenaire : salle;
    jdbc.update(
        "INSERT INTO salles_paires_distinctes (salle_a, salle_b)"
            + " VALUES (CAST(:a AS uuid), CAST(:b AS uuid)) ON CONFLICT DO NOTHING",
        Map.of("a", premiere, "b", seconde));
    jdbc.update("UPDATE salles SET doublon_signale = NULL WHERE id = :id", Map.of(CLE_ID, salleId));
    consigner(
        "doublon_salle",
        ENTITE_SALLE,
        salleId,
        "Salles déclarées distinctes",
        Map.of("paireA", premiere, "paireB", seconde, "doublonDe", salle, "doublon", partenaire));
    return true;
  }

  /**
   * Accepte le nom que Ticketmaster publie pour un artiste suivi.
   * @param artisteId artiste signalé
   * @return {@code true} si un signalement actif a été levé
   */
  @Transactional
  public boolean accepterNomPublie(final UUID artisteId) {
    Objects.requireNonNull(artisteId);
    final Boolean signale =
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM artiste_sources"
                + " WHERE artiste_id = :id AND necessite_intervention_le IS NOT NULL)",
            Map.of(CLE_ID, artisteId),
            Boolean.class);
    if (!Boolean.TRUE.equals(signale) || !artistes.ignorerIntervention(artisteId)) {
      return false;
    }
    consigner(
        "necessite_intervention",
        "artiste",
        artisteId,
        "Nom publié par Ticketmaster accepté",
        Map.of("intervention", artisteId.toString()));
    return true;
  }

  private void consigner(
      final String type,
      final String entiteType,
      final UUID entite,
      final String motif,
      final Map<String, String> avant) {
    decisions.consigner(
        new SignalementActif(0, type, entiteType, entite, Map.of()),
        DecisionsSignalement.ECARTEE,
        motif,
        decisions.etat(avant));
  }
}
