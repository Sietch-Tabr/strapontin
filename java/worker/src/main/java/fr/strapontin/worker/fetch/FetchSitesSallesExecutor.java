/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.fetch;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.core.ConcertFusionne;
import fr.strapontin.sources.sites.SourceSiteSalle;
import fr.strapontin.worker.maintenance.WorkerStatsService;
import fr.strapontin.worker.persister.PersisterConcerts;
import fr.strapontin.worker.persister.PersisterConcerts.ResultatPersistance;
import fr.strapontin.worker.persister.RecalculerMatchesService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Pipeline du job {@code fetch:sites-salles} : lecture du site de chaque salle
 * qui vend hors Ticketmaster et Eventim, dédoublonnage, persistance, absences.
 * Un site à la fois, une fois par jour : un site qui n'a pas répondu en entier
 * ne compte aucune absence.
 * @since 3.0.6
 * @author Kwaite
 */
class FetchSitesSallesExecutor {

  private static final Logger LOG = LoggerFactory.getLogger(FetchSitesSallesExecutor.class);
  private static final String TYPE_JOB = "fetch:sites-salles";
  // Le site liste tout ce qu'il programme : aucune date à venir n'est hors de sa
  // portée.
  private static final int ANNEES_DE_COUVERTURE = 10;
  // Un site d'une seule salle est déjà gardé par la page vide.
  private static final int SALLES_MIN_POUR_GARDE = 2;

  private final List<SourceSiteSalle> sites;
  private final PersisterConcerts persisterConcerts;
  private final RecalculerMatchesService recalculerMatchesService;
  private final FetchRapportage rapportage;
  private final WorkerFetchCommun commun;

  /* package-private : instancié uniquement par WorkerFetchService (même package). */
  FetchSitesSallesExecutor(
      final List<SourceSiteSalle> sites,
      final PersisterConcerts persisterConcerts,
      final RecalculerMatchesService recalculerMatchesService,
      final FetchRapportage rapportage,
      final WorkerFetchCommun commun) {
    this.sites = sites;
    this.persisterConcerts = persisterConcerts;
    this.recalculerMatchesService = recalculerMatchesService;
    this.rapportage = rapportage;
    this.commun = commun;
  }

  /* package-private : appelé par WorkerFetchService (même package). */
  void executer() {
    LOG.info("{} démarré", TYPE_JOB);
    rapportage
        .workerStatsService()
        .executerAvecStatsToleretErreur(LOG, TYPE_JOB, this::executerCycle);
  }

  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private WorkerStatsService.ResultatJob executerCycle() {
    ResultatPersistance resultat = new ResultatPersistance(0, 0);
    final List<String> echecs = new ArrayList<>();
    for (final SourceSiteSalle site : sites) {
      try {
        resultat = WorkerFetchCommun.accumuler(resultat, traiterSite(site));
      } catch (Exception e) {
        LOG.warn("{} {} échoué : {}", TYPE_JOB, site.nom(), e.getMessage());
        echecs.add(site.nom() + " : " + e.getMessage());
      }
    }
    commun.remonterEchecsLots(TYPE_JOB, echecs, sites.size(), List.of());
    recalculerMatchesService.recalculerMatches(null);
    rapportage.notificationDigestService().executerDigest("temps_reel");
    LOG.info("{} terminé", TYPE_JOB);
    return new WorkerStatsService.ResultatJob(
        resultat,
        !sites.isEmpty() && echecs.size() == sites.size() ? "tous les sites ont échoué" : null);
  }

  private ResultatPersistance traiterSite(final SourceSiteSalle site) {
    final List<ConcertBrut> lus = site.lireProgrammation();
    final List<String> sallesDuSite = sallesDuSite(site.identifiantSite());
    // Page vide alors que la base connaît des concerts à venir : plutôt une
    // mise en page changée qu'un programme vidé, aucune absence comptée.
    if (lus.isEmpty() && aDesConcertsAVenir(sallesDuSite)) {
      throw new IllegalStateException(
          "aucun concert lu alors que la base en connaît à venir : mise en page modifiée ?");
    }
    final List<ConcertFusionne> dedoublonnes = commun.resoudreEtDeduplicer(lus, LOG);
    LOG.info(
        "{} {} bruts={} dédoublonnés={}", TYPE_JOB, site.nom(), lus.size(), dedoublonnes.size());
    final String debut = horlogeDeLaBase();
    final ResultatPersistance resultat = persisterConcerts.persisterConcerts(dedoublonnes);
    final Map<String, String> sallesMuettes = sallesMuettes(sallesDuSite, debut);
    // Lecture complète : un concert que le site n'annonce plus gagne une absence,
    // sauf dans une salle dont le site ne rend plus rien.
    final List<String> sallesLues = new ArrayList<>(sallesDuSite);
    sallesLues.removeAll(sallesMuettes.keySet());
    commun.mettreAJourAbsencesSalles(
        sallesLues,
        debut,
        Map.of(SourceSiteSalle.SOURCE, LocalDate.now().plusYears(ANNEES_DE_COUVERTURE)));
    signalerSallesMuettes(site, sallesMuettes, sallesDuSite.size());
    return resultat;
  }

  // Dans un site à plusieurs salles, une salle qui n'a vu aucune de ses fiches
  // revue au cycle alors que la base en connaît à venir est plutôt une mise en page
  // changée qu'une salle vidée. Jugée sur la salle rattachée, pas sur les noms lus.
  private Map<String, String> sallesMuettes(final List<String> sallesDuSite, final String debut) {
    final Map<String, String> muettes = new LinkedHashMap<>();
    if (sallesDuSite.size() < SALLES_MIN_POUR_GARDE) {
      return muettes;
    }
    commun
        .obtenirJdbc()
        .query(
            """
            SELECT CAST(s.id AS text) AS id, s.nom FROM salles s
            WHERE CAST(s.id AS text) IN (:ids)
              AND EXISTS (SELECT 1 FROM evenements e
                          WHERE e.salle_id = s.id AND e.date >= CURRENT_DATE)
              AND NOT EXISTS (SELECT 1 FROM evenements e
                              JOIN observations o ON o.evenement_id = e.id
                              WHERE e.salle_id = s.id AND o.source = 'site_salle'
                                AND e.updated_at >= CAST(:debut AS timestamptz))
            ORDER BY s.nom
            """,
            Map.of("ids", sallesDuSite, "debut", debut),
            (rs, _) -> muettes.put(rs.getString("id"), rs.getString("nom")));
    return muettes;
  }

  private void signalerSallesMuettes(
      final SourceSiteSalle site, final Map<String, String> sallesMuettes, final int totalSalles) {
    if (sallesMuettes.isEmpty()) {
      return;
    }
    final List<String> messages = new ArrayList<>();
    for (final String nom : sallesMuettes.values()) {
      messages.add(
          site.nom()
              + " "
              + nom
              + " : aucun concert lu alors que la base en connaît à venir, aucune absence"
              + " comptée : mise en page modifiée ?");
    }
    commun.remonterEchecsLots(TYPE_JOB, messages, totalSalles, List.of());
  }

  private boolean aDesConcertsAVenir(final List<String> salleIds) {
    if (salleIds.isEmpty()) {
      return false;
    }
    final Long nombre =
        commun
            .obtenirJdbc()
            .queryForObject(
                "SELECT count(*) FROM evenements WHERE salle_id::text IN (:ids)"
                    + " AND date >= CURRENT_DATE",
                Map.of("ids", salleIds),
                Long.class);
    return nombre != null && nombre > 0;
  }

  /**
   * Les dates de mise à jour sont celles de la base : l'horloge de la JVM peut
   * en différer de quelques millisecondes, et un concert tout juste écrit
   * passerait pour non revu.
   */
  private String horlogeDeLaBase() {
    return commun
        .obtenirJdbc()
        .queryForObject("SELECT clock_timestamp()::text", Map.of(), String.class);
  }

  // Une salle rattachée au site (« triton ») ou à l'une de ses salles («
  // allmol:zion park »).
  private List<String> sallesDuSite(final String identifiantSite) {
    return commun
        .obtenirJdbc()
        .queryForList(
            """
            SELECT DISTINCT salle_id::text FROM salle_sources
            WHERE source = :source
              AND (identifiant_externe = :site OR identifiant_externe LIKE :prefixe)
            """,
            Map.of(
                "source",
                SourceSiteSalle.SOURCE,
                "site",
                identifiantSite,
                "prefixe",
                identifiantSite + ":%"),
            String.class);
  }
}
