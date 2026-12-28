/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import fr.strapontin.web.admin.RequeteDecisionFiches.Decision;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fiches d'un signalement : les lire côte à côte, puis en annuler, en écarter
 * ou en maintenir une ou plusieurs.
 * @since 3.2.9
 * @author Kwaite
 */
@Service
public class FichesSignaleesService {

  private static final String ENTITE_SALLE = "salle";
  private static final String CLE_FICHES = "fiches";
  private static final String CLE_JUMEAU = "jumeau";

  private final NamedParameterJdbcTemplate jdbc;
  private final DecisionsSignalement decisions;
  private final FichesSignaleesRepository repository;
  private final FermetureSignalementsCorriges fermeture;

  /* package-private : instancié par Spring et les tests du package. */
  FichesSignaleesService(
      final NamedParameterJdbcTemplate jdbc,
      final DecisionsSignalement decisions,
      final FichesSignaleesRepository repository,
      final FermetureSignalementsCorriges fermeture) {
    this.jdbc = jdbc;
    this.decisions = decisions;
    this.repository = repository;
    this.fermeture = fermeture;
  }

  /**
   * @param id identifiant du signalement
   * @return fiches concernées, vide si le signalement est inconnu, déjà traité
   *     ou d'un type sans fiche
   */
  @Transactional
  public Optional<List<FicheSignalee>> lister(final long id) {
    return decisions
        .lire(id)
        .filter(s -> ActionsSignalement.permet(s.type(), ActionsSignalement.FICHES))
        .map(this::fichesDe);
  }

  private List<FicheSignalee> fichesDe(final SignalementActif signalement) {
    if (ENTITE_SALLE.equals(signalement.entiteType())) {
      return repository.enAbsence(signalement.entiteId());
    }
    final List<UUID> ids = new ArrayList<>();
    ids.add(signalement.entiteId());
    if (signalement.detail(CLE_JUMEAU) != null) {
      ids.add(UUID.fromString(signalement.detail(CLE_JUMEAU)));
    }
    return repository.parIdentifiants(ids);
  }

  /**
   * Applique une décision à des fiches du signalement, puis le clôt s'il ne
   * reste rien à y décider.
   * @param id identifiant du signalement
   * @param requete décision et fiches choisies
   * @return {@code false} si le signalement est inconnu, déjà traité, ou si une
   *     fiche n'en fait pas partie
   */
  @Transactional
  public boolean decider(final long id, final RequeteDecisionFiches requete) {
    Objects.requireNonNull(requete);
    final Optional<SignalementActif> lu =
        decisions
            .lire(id)
            .filter(s -> ActionsSignalement.permet(s.type(), ActionsSignalement.FICHES));
    if (lu.isEmpty()) {
      return false;
    }
    final SignalementActif signalement = lu.get();
    final List<UUID> concernees = fichesDe(signalement).stream().map(FicheSignalee::id).toList();
    if (!new HashSet<>(concernees).containsAll(requete.fiches())) {
      return false;
    }
    final String avant = decisions.instantane(List.of(), requete.fiches());
    repository.appliquer(requete.decision(), requete.fiches());
    final boolean enSalle = ENTITE_SALLE.equals(signalement.entiteType());
    final String resolution =
        requete.decision() == Decision.MAINTENIR && !enSalle
            ? DecisionsSignalement.ECARTEE
            : DecisionsSignalement.CORRIGEE;
    final String motif = motif(requete, concernees.size());
    if (enSalle && Set.copyOf(requete.fiches()).size() < concernees.size()) {
      decisions.consigner(signalement, resolution, motif, avant);
      fermeture.fermer();
    } else {
      decisions.clore(signalement, resolution, motif, avant);
    }
    return true;
  }

  private static String motif(final RequeteDecisionFiches requete, final int total) {
    final int nombre = requete.fiches().size();
    final String quoi = nombre == 1 ? "1 fiche" : nombre + " fiches";
    return switch (requete.decision()) {
      case ANNULER -> "Séance annulée : " + quoi + " sur " + total;
      case ECARTER -> "Fiche en trop masquée : " + quoi + " sur " + total;
      case MAINTENIR -> "Séance maintenue : " + quoi + " sur " + total;
    };
  }

  /**
   * Déclare que la salle d'un créneau double a plusieurs scènes : ses autres
   * créneaux doubles se referment avec lui.
   * @param id identifiant du signalement
   * @return {@code false} si le signalement est inconnu, déjà traité ou sans salle
   */
  @Transactional
  public boolean declarerPlusieursScenes(final long id) {
    final Optional<SignalementActif> lu =
        decisions
            .lire(id)
            .filter(s -> ActionsSignalement.permet(s.type(), ActionsSignalement.PLUSIEURS_SCENES));
    if (lu.isEmpty()) {
      return false;
    }
    final List<UUID> salles =
        jdbc.queryForList(
            "SELECT salle_id FROM evenements"
                + " WHERE id = CAST(:id AS uuid) AND salle_id IS NOT NULL",
            Map.of("id", lu.get().entiteId().toString()),
            UUID.class);
    if (salles.isEmpty()) {
      return false;
    }
    final String avant = decisions.instantane(salles, List.of());
    jdbc.update(
        "UPDATE salles SET plusieurs_scenes = true WHERE id IN (:" + CLE_FICHES + ")",
        Map.of(CLE_FICHES, salles));
    decisions.clore(
        lu.get(), DecisionsSignalement.CORRIGEE, "Salle déclarée à plusieurs scènes", avant);
    fermeture.fermer();
    return true;
  }
}
