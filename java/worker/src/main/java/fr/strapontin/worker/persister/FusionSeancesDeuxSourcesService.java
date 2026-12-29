/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import fr.strapontin.core.TitresDeSpectacle;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Fusion nocturne des séances que deux billetteries publient chacune à leur
 * manière : sous deux intitulés au même créneau, ou l'une sans heure.
 * @since 3.1.2
 * @author Kwaite
 */
@Service
public class FusionSeancesDeuxSourcesService {

  /**
   * Créneaux à deux fiches à partir desquels une salle est un théâtre à
   * plusieurs scènes : deux fiches au même créneau y sont deux spectacles.
   */
  public static final int SEUIL_CRENEAUX_SALLE_MULTIPLE = 4;

  private final NamedParameterJdbcTemplate jdbc;
  private final FusionEvenementsArtisteService fusionEvenements;

  /**
   * @param jdbc accès JDBC
   * @param fusionEvenements fusion d'une paire d'événements
   */
  public FusionSeancesDeuxSourcesService(
      final NamedParameterJdbcTemplate jdbc,
      final FusionEvenementsArtisteService fusionEvenements) {
    this.jdbc = jdbc;
    this.fusionEvenements = fusionEvenements;
  }

  /**
   * Même séance publiée sans heure par une billetterie et à une heure par
   * l'autre : la fiche sans heure rejoint la fiche horodatée quand elles sont
   * les seules, du même artiste, de la même salle et du même jour, de sources
   * différentes, dans une salle non signalée comme mélangeant plusieurs lieux.
   * La fiche sans heure peut déjà être absente, la fiche horodatée est vivante.
   * @return nombre de fusions effectuées
   */
  public int fusionnerSeancesSansHeure() {
    final List<Map<String, Object>> paires =
        jdbc.queryForList(
            """
            WITH ev AS (
              SELECT e.id, e.salle_id, e.date, e.heure, e.artiste_norm,
                     bool_or(o.source = 'ticketmaster') AS tm, bool_or(o.source = 'eventim') AS evt
              FROM evenements e JOIN observations o ON o.evenement_id = e.id
              WHERE e.date >= CURRENT_DATE AND e.salle_id IS NOT NULL
                AND (e.absences_consecutives < :seuil OR e.heure IS NULL)
              GROUP BY e.id),
            paires AS (
              SELECT s.id AS sans_heure, h.id AS avec_heure, s.salle_id
              FROM ev s JOIN ev h ON h.salle_id = s.salle_id AND h.date = s.date
                       AND h.artiste_norm = s.artiste_norm
              WHERE s.heure IS NULL AND h.heure IS NOT NULL
                AND NOT (s.tm = h.tm AND s.evt = h.evt))
            SELECT p.sans_heure, p.avec_heure
            FROM paires p JOIN salles sa ON sa.id = p.salle_id
            WHERE (SELECT count(*) FROM paires q WHERE q.sans_heure = p.sans_heure) = 1
              AND (SELECT count(*) FROM paires q WHERE q.avec_heure = p.avec_heure) = 1
              AND\
            """
                + SalleFiable.condition("sa"),
            Map.of("seuil", FusionEvenementsArtisteService.SEUIL_ABSENCES_FICHE_PERIMEE));
    for (final Map<String, Object> paire : paires) {
      fusionEvenements.fusionnerDansFicheVivante(
          (UUID) paire.get("avec_heure"),
          (UUID) paire.get("sans_heure"),
          "même séance, deux sources, une seule heure publiée");
    }
    return paires.size();
  }

  /**
   * Même spectacle sous deux intitulés (« of Mtsensk » / « de Mzensk ») : seuls
   * événements de leur salle au créneau, Ticketmaster seul et Eventim seul, sans
   * artiste reconnu ni fiche annulée ; dans un théâtre à plusieurs scènes, les
   * intitulés doivent aussi se ressembler. À appeler après les contrôles.
   * @return nombre de fusions effectuées
   */
  public int fusionnerMemeCreneauDeuxSources() {
    final List<Map<String, Object>> paires =
        jdbc.queryForList(
            """
            WITH ev AS (
              SELECT e.id, e.salle_id, e.date, e.heure, e.artiste_id, e.artiste_norm,
                     bool_or(o.source = 'ticketmaster') AS tm, bool_or(o.source = 'eventim') AS evt
              FROM evenements e JOIN observations o ON o.evenement_id = e.id
              WHERE e.date >= CURRENT_DATE AND e.salle_id IS NOT NULL AND e.heure IS NOT NULL
                AND e.statut IS DISTINCT FROM 'cancelled'
              GROUP BY e.id),
            creneaux AS (
              SELECT salle_id, date, heure FROM ev GROUP BY salle_id, date, heure
              HAVING count(*) = 2
                 AND count(*) FILTER (WHERE tm AND NOT evt) = 1
                 AND count(*) FILTER (WHERE evt AND NOT tm) = 1
                 AND count(*) FILTER (WHERE artiste_id IS NOT NULL) = 0)
            SELECT t.id AS cible, v.id AS source, c.salle_id,
                   t.artiste_norm AS titre_cible, v.artiste_norm AS titre_source
            FROM creneaux c
            JOIN salles s ON s.id = c.salle_id
            JOIN ev t ON t.salle_id = c.salle_id AND t.date = c.date AND t.heure = c.heure
                     AND t.tm AND NOT t.evt
            JOIN ev v ON v.salle_id = c.salle_id AND v.date = c.date AND v.heure = c.heure
                     AND v.evt AND NOT v.tm
            WHERE\
            """
                + SalleFiable.condition("s"),
            Map.of());
    final Set<UUID> sallesAPlusieursScenes = paires.isEmpty() ? Set.of() : sallesAPlusieursScenes();
    int fusions = 0;
    for (final Map<String, Object> paire : paires) {
      // Théâtre à plusieurs scènes : deux fiches au même créneau sont deux
      // spectacles, seule une ressemblance de titres prouve la même séance.
      if (sallesAPlusieursScenes.contains((UUID) paire.get("salle_id"))
          && !TitresDeSpectacle.sontVariantes(
              (String) paire.get("titre_cible"), (String) paire.get("titre_source"))) {
        continue;
      }
      fusionEvenements.fusionnerDansFicheVivante(
          (UUID) paire.get("cible"), (UUID) paire.get("source"), "même créneau, deux sources");
      fusions++;
    }
    return fusions;
  }

  /**
   * Même séance publiée par le site de la salle et par une billetterie, même
   * sous deux intitulés : la fiche du site rejoint celle de la billetterie, au
   * nom de l'artiste. Les paires que {@link PairesSiteBilletterie} ne tranche
   * pas sont signalées par les contrôles d'invariants.
   * @return nombre de fusions effectuées
   */
  public int fusionnerSiteDeSalleEtBilletterie() {
    int fusions = 0;
    for (final PairesSiteBilletterie.Paire paire : new PairesSiteBilletterie(jdbc).lister()) {
      if (paire.verdict() == PairesSiteBilletterie.Verdict.MEME_SEANCE) {
        fusionEvenements.fusionnerDansFicheVivante(
            paire.billetterie(), paire.site(), "même séance, site de la salle et billetterie");
        fusions++;
      }
    }
    return fusions;
  }

  /**
   * Un spectacle à deux têtes d'affiche publié par une billetterie sous l'un
   * des noms et par l'autre sous les deux (Vitaa et Slimane) : au même créneau
   * d'une salle, la fiche d'un artiste que le plateau de l'autre nomme rejoint
   * cette fiche. Seuls événements de leur salle au créneau, fiches vivantes,
   * salle fiable. À appeler après les contrôles.
   * @return nombre de fusions effectuées
   */
  public int fusionnerCoTetesDAffiche() {
    final List<Map<String, Object>> paires =
        jdbc.queryForList(
            """
            WITH creneaux AS (
              SELECT salle_id, date, heure FROM evenements
              WHERE date >= CURRENT_DATE AND salle_id IS NOT NULL AND heure IS NOT NULL
                AND statut IS DISTINCT FROM 'cancelled'
              GROUP BY salle_id, date, heure HAVING count(*) = 2)
            SELECT cible.id AS cible, source.id AS source
            FROM creneaux c
            JOIN salles s ON s.id = c.salle_id
            JOIN evenements cible ON cible.salle_id = c.salle_id AND cible.date = c.date
                                 AND cible.heure = c.heure
            JOIN evenements source ON source.salle_id = c.salle_id AND source.date = c.date
                                  AND source.heure = c.heure AND source.id <> cible.id
            WHERE cible.statut IS DISTINCT FROM 'cancelled'
              AND source.statut IS DISTINCT FROM 'cancelled'
              AND cible.absences_consecutives < :seuil
              AND source.maintenu_le IS NULL
              AND EXISTS (SELECT 1 FROM evenement_artistes p
                          WHERE p.evenement_id = cible.id AND p.artiste_norm = source.artiste_norm)
              AND NOT EXISTS (SELECT 1 FROM evenement_artistes p
                              WHERE p.evenement_id = source.id
                                AND p.artiste_norm = cible.artiste_norm)
              AND\
            """
                + SalleFiable.condition("s"),
            Map.of("seuil", FusionEvenementsArtisteService.SEUIL_ABSENCES_FICHE_PERIMEE));
    for (final Map<String, Object> paire : paires) {
      fusionEvenements.fusionnerDansFicheVivante(
          (UUID) paire.get("cible"),
          (UUID) paire.get("source"),
          "co-tête d'affiche du même créneau");
    }
    return paires.size();
  }

  // Une fiche périmée ne compte pas : une série sous deux titres classerait sa
  // salle à tort.
  private Set<UUID> sallesAPlusieursScenes() {
    final List<UUID> creneauxDoubles =
        jdbc.query(
            """
            SELECT salle_id FROM evenements
            WHERE date >= CURRENT_DATE AND salle_id IS NOT NULL AND heure IS NOT NULL
              AND statut IS DISTINCT FROM 'cancelled'
              AND absences_consecutives < :seuil
            GROUP BY salle_id, date, heure HAVING count(*) >= 2
            """,
            Map.of("seuil", FusionEvenementsArtisteService.SEUIL_ABSENCES_FICHE_PERIMEE),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    final Set<UUID> salles =
        creneauxDoubles.stream()
            .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
            .entrySet()
            .stream()
            .filter(e -> e.getValue() >= SEUIL_CRENEAUX_SALLE_MULTIPLE)
            .map(Map.Entry::getKey)
            .collect(Collectors.toCollection(HashSet::new));
    // Les salles déclarées à plusieurs scènes par l'administrateur comptent
    // d'office.
    salles.addAll(
        jdbc.query(
            "SELECT id FROM salles WHERE plusieurs_scenes",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class)));
    return salles;
  }

  /**
   * Un même programme publié par Eventim sous deux variantes d'intitulé au même
   * créneau d'un lieu (Madeleine) : seuls événements de leur salle au créneau,
   * Eventim seul, sans artiste reconnu ni fiche annulée, intitulés
   * partageant l'essentiel de leurs mots. À appeler après les contrôles.
   * @return nombre de fusions effectuées
   */
  public int fusionnerVariantesDeTitreEventim() {
    final List<Map<String, Object>> paires =
        jdbc.queryForList(
            """
            WITH ev AS (
              SELECT e.id, e.salle_id, e.date, e.heure, e.artiste_norm
              FROM evenements e JOIN observations o ON o.evenement_id = e.id
              WHERE e.date >= CURRENT_DATE AND e.salle_id IS NOT NULL AND e.heure IS NOT NULL
                AND e.artiste_id IS NULL AND e.statut IS DISTINCT FROM 'cancelled'
              GROUP BY e.id
              HAVING bool_and(o.source = 'eventim'))
            SELECT c.a, c.b, c.titre_a, c.titre_b
            FROM (
              SELECT salle_id,
                     (array_agg(id ORDER BY id))[1] AS a, (array_agg(id ORDER BY id))[2] AS b,
                     (array_agg(artiste_norm ORDER BY id))[1] AS titre_a,
                     (array_agg(artiste_norm ORDER BY id))[2] AS titre_b
              FROM ev GROUP BY salle_id, date, heure HAVING count(*) = 2) c
            JOIN salles s ON s.id = c.salle_id
            WHERE\
            """
                + SalleFiable.condition("s"),
            Map.of());
    int fusions = 0;
    for (final Map<String, Object> paire : paires) {
      if (TitresDeSpectacle.sontVariantes(
          (String) paire.get("titre_a"), (String) paire.get("titre_b"))) {
        fusionEvenements.fusionnerPaireChoisie(
            (UUID) paire.get("a"),
            (UUID) paire.get("b"),
            "même programme sous deux intitulés Eventim");
        fusions++;
      }
    }
    return fusions;
  }
}
