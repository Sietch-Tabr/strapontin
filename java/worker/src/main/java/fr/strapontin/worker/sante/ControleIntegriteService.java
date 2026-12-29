/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import fr.strapontin.core.SalleHierarchie;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Contrôles d'intégrité généralistes du référentiel, journalisation
 * seule, jamais de correction automatique (détail : CLAUDE.md,
 * Modèle événement canonique).
 * @since 2.9.0
 * @author Kwaite
 */
@Service
public class ControleIntegriteService {

  private static final Logger LOG = LoggerFactory.getLogger(ControleIntegriteService.class);

  /**
   * Signale un événement futur sans {@code salle_id} ni {@code artiste_id}
   * avant que {@code WorkerPurgeService.executerPurgerConcertsHorsPortee}
   * (seuil 30 jours) ne le suggère à la suppression — un signal précoce
   * distinct d'une action déjà en cours.
   */
  private static final int SEUIL_JOURS_EVENEMENT_ORPHELIN = 14;

  private final NamedParameterJdbcTemplate jdbc;
  private final SignalementMatchingService signalementMatchingService;
  private final ControleDispersionGeo dispersionGeo;
  private final ControleInvariantsDonnees invariants;

  /**
   * @param jdbc accès JDBC
   * @param signalementMatchingService journalisation des invariants violés
   */
  public ControleIntegriteService(
      final NamedParameterJdbcTemplate jdbc,
      final SignalementMatchingService signalementMatchingService) {
    this.jdbc = jdbc;
    this.signalementMatchingService = signalementMatchingService;
    this.dispersionGeo = new ControleDispersionGeo(jdbc, signalementMatchingService);
    this.invariants = new ControleInvariantsDonnees(jdbc, signalementMatchingService);
  }

  /**
   * @return paires de salles au même lieu sous des noms désignant sans
   *     ambiguïté ce lieu, à fusionner avant les contrôles
   */
  public List<UUID[]> pairesMemeLieuFortes() {
    return dispersionGeo.pairesMemeLieuFortes();
  }

  /**
   * Exécute les invariants, dont {@link ControleDispersionGeo} et
   * {@link ControleInvariantsDonnees}.
   * @return nombre de signalements nouvellement posés, tous invariants
   */
  public int verifier() {
    int signales = 0;
    signales += verifierCyclesSalleParent();
    signales += verifierCoherenceDeptSalle();
    signales += verifierEvenementsOrphelinsAnciens();
    signales += verifierSourcesOrphelines();
    fermerSignalementsEvenementiels();
    signales += dispersionGeo.verifier();
    signales += invariants.verifier();
    LOG.info("controle:integrite signales={}", signales);
    return signales;
  }

  /**
   * Réutilise {@link SalleHierarchie#creeraitCycle} avec le lien de parenté
   * réel déjà en base (plutôt qu'un candidat hypothétique) pour détecter un
   * cycle déjà présent dans les données.
   */
  private int verifierCyclesSalleParent() {
    final Map<UUID, UUID> parentParSalle = new HashMap<>();
    for (final Map<String, Object> ligne :
        jdbc.queryForList("SELECT id, salle_parent_id FROM salles", Map.of())) {
      parentParSalle.put((UUID) ligne.get("id"), (UUID) ligne.get("salle_parent_id"));
    }

    final List<UUID> sallesEnCycle = new ArrayList<>();
    for (final Map.Entry<UUID, UUID> entree : parentParSalle.entrySet()) {
      final UUID salleId = entree.getKey();
      final UUID parentId = entree.getValue();
      if (parentId == null) {
        continue;
      }
      if (SalleHierarchie.creeraitCycle(parentId, salleId, parentParSalle::get)) {
        signalementMatchingService.signaler(
            "cycle_salle_parent",
            "salle",
            salleId,
            "haute",
            Map.of("salleParentId", parentId.toString()));
        sallesEnCycle.add(salleId);
      }
    }
    signalementMatchingService.clore("cycle_salle_parent", sallesEnCycle);
    return sallesEnCycle.size();
  }

  /**
   * Compare {@code salles.dept} au département majoritaire des événements qui
   * lui sont rattachés — une divergence signe soit un {@code dept} obsolète
   * (déménagement jamais répercuté), soit un mauvais rattachement de concerts à
   * cette salle.
   */
  private int verifierCoherenceDeptSalle() {
    final List<Map<String, Object>> lignes =
        jdbc.queryForList(
            """
            SELECT salle_id, dept_salle FROM (
              SELECT s.id AS salle_id, s.dept AS dept_salle, e.dept AS dept_majoritaire,
                     ROW_NUMBER() OVER (PARTITION BY s.id ORDER BY COUNT(*) DESC) AS rang
              FROM salles s
              JOIN evenements e ON e.salle_id = s.id AND e.dept IS NOT NULL
              WHERE s.dept IS NOT NULL AND s.dept_admin_le IS NULL
              GROUP BY s.id, s.dept, e.dept
            ) t
            WHERE rang = 1 AND dept_salle != dept_majoritaire
            """,
            Map.of());

    final List<UUID> sallesIncoherentes = new ArrayList<>();
    for (final Map<String, Object> ligne : lignes) {
      final UUID salleId = (UUID) ligne.get("salle_id");
      signalementMatchingService.signaler(
          "incoherence_dept_salle",
          "salle",
          salleId,
          "basse",
          Map.of("deptSalle", ligne.get("dept_salle")));
      sallesIncoherentes.add(salleId);
    }
    signalementMatchingService.clore("incoherence_dept_salle", sallesIncoherentes);
    return sallesIncoherentes.size();
  }

  private int verifierEvenementsOrphelinsAnciens() {
    final List<UUID> ids =
        jdbc.query(
            """
            SELECT id FROM evenements
            WHERE salle_id IS NULL AND artiste_id IS NULL AND date >= CURRENT_DATE
              AND updated_at < now() - make_interval(days => :seuilJours)
              AND suppression_suggeree_le IS NULL AND decision_admin IS NULL
            """,
            Map.of("seuilJours", SEUIL_JOURS_EVENEMENT_ORPHELIN),
            (rs, _) -> rs.getObject("id", UUID.class));

    for (final UUID id : ids) {
      signalementMatchingService.signaler(
          "evenement_orphelin_ancien", "evenement", id, "basse", null);
    }
    signalementMatchingService.clore("evenement_orphelin_ancien", ids);
    return ids.size();
  }

  /**
   * Une source référençant une entité sans le moindre événement associé (jamais
   * un seul, pas seulement une absence récente) signe un mapping erroné ou un
   * identifiant mort dès l'origine.
   */
  private int verifierSourcesOrphelines() {
    int signalees = 0;
    signalees += verifierSourcesOrphelines(TypeEntiteSource.ARTISTE);
    signalees += verifierSourcesOrphelines(TypeEntiteSource.SALLE);
    fermerSourcesOrphelinesResolues();
    return signalees;
  }

  /**
   * Un signalement dont l'entité n'a plus de source sans événement (événement
   * apparu depuis, mapping ou entité supprimés) est clos : il s'accumulait
   * sinon jusqu'à une revue manuelle complète.
   */
  private void fermerSourcesOrphelinesResolues() {
    final int fermes =
        jdbc.update(
            """
            UPDATE signalements_matching sm SET resolu_le = now()
            WHERE sm.type = 'source_orpheline' AND sm.resolu_le IS NULL
              AND NOT (
                (sm.entite_type = 'artiste' AND EXISTS (
                    SELECT 1 FROM artiste_sources s WHERE s.artiste_id = sm.entite_id
                      AND NOT EXISTS (SELECT 1 FROM evenements e WHERE e.artiste_id = s.artiste_id)
                      AND NOT EXISTS (SELECT 1 FROM user_artistes u
                                      WHERE u.artiste_id = s.artiste_id)))
                OR (sm.entite_type = 'salle' AND EXISTS (
                    SELECT 1 FROM salle_sources s WHERE s.salle_id = sm.entite_id
                      AND NOT EXISTS (SELECT 1 FROM evenements e WHERE e.salle_id = s.salle_id)
                      AND NOT EXISTS (SELECT 1 FROM user_salles u WHERE u.salle_id = s.salle_id))))
            """,
            Map.of());
    if (fermes > 0) {
      LOG.info("controle-integrite source_orpheline clos automatiquement={}", fermes);
    }
  }

  /**
   * TypeEntiteSource exclut structurellement tout appel avec un couple
   * table/colonne non constant — seule la requête SQL elle-même varie selon le
   * type, jamais construite par concaténation d'une valeur passée en paramètre.
   */
  private int verifierSourcesOrphelines(final TypeEntiteSource type) {
    final String sql =
        switch (type) {
          case ARTISTE ->
              "SELECT artiste_id AS entite_id, source, identifiant_externe FROM artiste_sources s"
                  + " WHERE NOT EXISTS (SELECT 1 FROM evenements e WHERE e.artiste_id ="
                  + " s.artiste_id)"
                  + " AND NOT EXISTS (SELECT 1 FROM user_artistes u WHERE u.artiste_id ="
                  + " s.artiste_id)";
          case SALLE ->
              "SELECT salle_id AS entite_id, source, identifiant_externe FROM salle_sources s"
                  + " WHERE NOT EXISTS (SELECT 1 FROM evenements e WHERE e.salle_id = s.salle_id)"
                  + " AND NOT EXISTS (SELECT 1 FROM user_salles u WHERE u.salle_id = s.salle_id)";
        };
    final String entiteType = type == TypeEntiteSource.ARTISTE ? "artiste" : "salle";

    final List<Map<String, Object>> lignes = jdbc.queryForList(sql, Map.of());
    int signalees = 0;
    for (final Map<String, Object> ligne : lignes) {
      final UUID entiteId = (UUID) ligne.get("entite_id");
      signalementMatchingService.signaler(
          "source_orpheline",
          entiteType,
          entiteId,
          "basse",
          Map.of(
              "source", ligne.get("source"),
              "identifiantExterne", ligne.get("identifiant_externe")));
      signalees++;
    }
    return signalees;
  }

  /**
   * Signalements posés au fil d'un événement (enrichissement, fetch) plutôt
   * qu'énumérés à chaque passage : refermés ici dès que leur condition a
   * disparu.
   */
  private void fermerSignalementsEvenementiels() {
    jdbc.update(
        """
        UPDATE signalements_matching sm SET resolu_le = now()
        WHERE sm.type = 'collision_wikidata_salle' AND sm.resolu_le IS NULL
          AND (NOT EXISTS (SELECT 1 FROM salles s
                           WHERE s.id = sm.entite_id AND s.wikidata_id IS NULL)
               OR NOT EXISTS (SELECT 1 FROM salles p
                              WHERE p.wikidata_id = sm.details ->> 'wikidataId'
                                AND p.id <> sm.entite_id))
        """,
        Map.of());
    jdbc.update(
        """
        UPDATE signalements_matching sm SET resolu_le = now()
        WHERE sm.type = 'collision_wikidata_artiste' AND sm.resolu_le IS NULL
          AND (NOT EXISTS (SELECT 1 FROM artistes a
                           WHERE a.id = sm.entite_id AND a.wikidata_id IS NULL)
               OR NOT EXISTS (SELECT 1 FROM artistes p
                              WHERE p.wikidata_id = sm.details ->> 'wikidataId'
                                AND p.id <> sm.entite_id))
        """,
        Map.of());
    jdbc.update(
        """
        UPDATE signalements_matching sm SET resolu_le = now()
        WHERE sm.type = 'wikidata_ambiguite' AND sm.entite_type = 'artiste'
          AND sm.resolu_le IS NULL
          AND NOT EXISTS (SELECT 1 FROM artistes a
                          WHERE a.id = sm.entite_id AND a.wikidata_id IS NULL)
        """,
        Map.of());
  }
}
