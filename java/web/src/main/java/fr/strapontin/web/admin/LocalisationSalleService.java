/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import fr.strapontin.sources.PositionDepartement;
import fr.strapontin.sources.enrichissement.ClientNominatim;
import fr.strapontin.web.BudgetRecherchesExternes;
import fr.strapontin.web.ErreurMetier;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Position, commune et département d'une salle signalée : adresses proposées
 * par OpenStreetMap, puis valeurs retenues par l'administrateur, que ni la
 * collecte ni les contrôles nocturnes ne remplacent.
 * @since 3.2.9
 * @author Kwaite
 */
@Service
public class LocalisationSalleService {

  // Une seconde par appel : au-delà, l'attente dans l'interface devient longue.
  private static final int PROPOSITIONS_MAX = 2;
  private static final String CLE_SALLE = "salle";

  private final NamedParameterJdbcTemplate jdbc;
  private final DecisionsSignalement decisions;
  private final FermetureSignalementsCorriges fermeture;
  private final ClientNominatim nominatim;
  private final BudgetRecherchesExternes budget;

  /* package-private : instancié par Spring et les tests du package. */
  LocalisationSalleService(
      final NamedParameterJdbcTemplate jdbc,
      final DecisionsSignalement decisions,
      final FermetureSignalementsCorriges fermeture,
      final ClientNominatim nominatim,
      final BudgetRecherchesExternes budget) {
    this.jdbc = jdbc;
    this.decisions = decisions;
    this.fermeture = fermeture;
    this.nominatim = nominatim;
    this.budget = budget;
  }

  /**
   * Situation connue de la salle et adresses trouvées. Hors transaction : la
   * recherche externe ne doit pas retenir de connexion.
   * @param id identifiant du signalement
   * @return proposition, vide si le signalement est inconnu ou déjà traité
   */
  public Optional<PropositionLocalisation> proposer(final long id) {
    return situationActuelle(id)
        .map(actuelle -> new PropositionLocalisation(actuelle, chercher(actuelle)));
  }

  private Optional<PropositionLocalisation.Situation> situationActuelle(final long id) {
    return jdbc
        .query(
            "SELECT COALESCE(s.nom_affiche, s.nom) AS nom, s.latitude, s.longitude, s.ville, s.dept"
                + " FROM signalements_matching sm JOIN salles s ON s.id = sm.entite_id"
                + " WHERE sm.id = :id AND sm.entite_type = 'salle' AND sm.resolu_le IS NULL",
            Map.of("id", id),
            (rs, _) ->
                new PropositionLocalisation.Situation(
                    rs.getString("nom"),
                    rs.getObject("latitude", Double.class),
                    rs.getObject("longitude", Double.class),
                    rs.getString("ville"),
                    rs.getString("dept")))
        .stream()
        .findFirst();
  }

  private List<PropositionLocalisation.Situation> chercher(
      final PropositionLocalisation.Situation salle) {
    if (!budget.consommer(BudgetRecherchesExternes.Service.NOMINATIM)) {
      return List.of();
    }
    final String requete = salle.ville() != null ? salle.nom() + ", " + salle.ville() : salle.nom();
    final List<PropositionLocalisation.Situation> propositions = new ArrayList<>();
    for (final ClientNominatim.LieuOsm lieu : nominatim.rechercherLieux(requete, null).lieux()) {
      if (propositions.size() == PROPOSITIONS_MAX) {
        break;
      }
      final ClientNominatim.Coordonnees position = lieu.position();
      if (PositionDepartement.plausible(salle.dept(), position.latitude(), position.longitude())) {
        propositions.add(completer(lieu));
      }
    }
    return propositions;
  }

  private PropositionLocalisation.Situation completer(final ClientNominatim.LieuOsm lieu) {
    final ClientNominatim.ResultatCommune commune =
        budget.consommer(BudgetRecherchesExternes.Service.NOMINATIM)
            ? nominatim.communeDe(lieu.position())
            : new ClientNominatim.ResultatCommune(Optional.empty(), Optional.empty(), false);
    return new PropositionLocalisation.Situation(
        lieu.nom(),
        lieu.position().latitude(),
        lieu.position().longitude(),
        commune.commune().orElse(lieu.etiquettes().get(ClientNominatim.ETIQUETTE_COMMUNE)),
        commune.departement().orElse(null));
  }

  /**
   * Enregistre la situation retenue et clôt le signalement ; les autres
   * signalements de la salle que ces valeurs corrigent se referment aussi.
   * @param id identifiant du signalement
   * @param requete valeurs retenues, un champ absent n'est pas modifié
   * @return {@code false} si le signalement est inconnu, déjà traité ou sans salle
   * @throws ErreurMetier si la position est hors du département
   */
  @Transactional
  public boolean enregistrer(final long id, final RequeteLocalisation requete) {
    Objects.requireNonNull(requete);
    final Optional<SignalementActif> lu =
        decisions.lire(id).filter(s -> CLE_SALLE.equals(s.entiteType()));
    if (lu.isEmpty()) {
      return false;
    }
    final UUID salle = lu.get().entiteId();
    verifierPosition(salle, requete);
    final String avant = decisions.instantane(List.of(salle), fichesAVenir(salle));
    ecrire(salle, requete);
    decisions.clore(lu.get(), DecisionsSignalement.CORRIGEE, motif(requete), avant);
    fermeture.fermer();
    return true;
  }

  private List<UUID> fichesAVenir(final UUID salle) {
    return jdbc.queryForList(
        "SELECT id FROM evenements WHERE salle_id = :salle AND date >= CURRENT_DATE",
        Map.of(CLE_SALLE, salle),
        UUID.class);
  }

  private void verifierPosition(final UUID salle, final RequeteLocalisation requete) {
    if (requete.latitude() == null) {
      return;
    }
    final String dept =
        requete.dept() != null
            ? requete.dept()
            : jdbc.queryForObject(
                "SELECT dept FROM salles WHERE id = :salle",
                Map.of(CLE_SALLE, salle),
                String.class);
    if (!PositionDepartement.plausible(dept, requete.latitude(), requete.longitude())) {
      throw new ErreurMetier("Position hors du département " + dept + ".");
    }
  }

  private void ecrire(final UUID salle, final RequeteLocalisation requete) {
    final MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue(CLE_SALLE, salle)
            .addValue("latitude", requete.latitude(), Types.DOUBLE)
            .addValue("longitude", requete.longitude(), Types.DOUBLE)
            .addValue("ville", requete.ville(), Types.VARCHAR)
            .addValue("dept", requete.dept(), Types.VARCHAR);
    jdbc.update(
        """
        UPDATE salles SET
          latitude = COALESCE(:latitude, latitude), longitude = COALESCE(:longitude, longitude),
          origine_position = CASE WHEN CAST(:latitude AS double precision) IS NULL
                                  THEN origine_position ELSE 'administrateur' END,
          position_admin_le = CASE WHEN CAST(:latitude AS double precision) IS NULL
                                   THEN position_admin_le ELSE now() END,
          ville = COALESCE(:ville, ville),
          ville_admin_le = CASE WHEN CAST(:ville AS text) IS NULL THEN ville_admin_le ELSE now() END,
          dept = COALESCE(:dept, dept),
          dept_admin_le = CASE WHEN CAST(:dept AS text) IS NULL THEN dept_admin_le ELSE now() END
        WHERE id = :salle
        """,
        params);
    // Chaque fiche porte sa commune : sans report, l'ancienne resterait.
    jdbc.update(
        """
        UPDATE evenements e SET
          ville = CASE WHEN s.ville_admin_le IS NULL THEN COALESCE(e.ville, s.ville)
                       ELSE s.ville END,
          dept = CASE WHEN s.dept_admin_le IS NULL THEN COALESCE(e.dept, s.dept) ELSE s.dept END
        FROM salles s
        WHERE s.id = :salle AND e.salle_id = s.id AND e.date >= CURRENT_DATE
          AND (e.ville IS DISTINCT FROM s.ville OR e.dept IS DISTINCT FROM s.dept)
        """,
        params);
  }

  private static String motif(final RequeteLocalisation requete) {
    final List<String> valeurs = new ArrayList<>();
    if (requete.latitude() != null) {
      valeurs.add("position");
    }
    if (requete.ville() != null) {
      valeurs.add("commune " + requete.ville());
    }
    if (requete.dept() != null) {
      valeurs.add("département " + requete.dept());
    }
    return "Renseigné : " + String.join(", ", valeurs);
  }
}
