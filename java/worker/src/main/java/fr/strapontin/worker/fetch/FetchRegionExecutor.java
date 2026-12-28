/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.fetch;

import fr.strapontin.core.Classement;
import fr.strapontin.core.ConcertBrut;
import fr.strapontin.core.ConcertFusionne;
import fr.strapontin.core.Normalisation;
import fr.strapontin.sources.ResultatRegion;
import fr.strapontin.sources.SourceConcerts;
import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.maintenance.WorkerStatsService;
import fr.strapontin.worker.persister.PersistanceIncompleteException;
import fr.strapontin.worker.persister.PersisterConcerts;
import fr.strapontin.worker.persister.PersisterConcerts.ResultatPersistance;
import fr.strapontin.worker.persister.RecalculerMatchesService;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Pipeline complet du job {@code fetch:region} : fetch par département
 * auprès de toutes les sources, dédoublonnage, résolution du nom
 * canonique, persistance par lot, suivi des absences — extrait de
 * {@link WorkerFetchService}.
 * @since 2.9.1
 * @author Kwaite
 */
class FetchRegionExecutor {

  private static final Logger LOG = LoggerFactory.getLogger(FetchRegionExecutor.class);
  private static final int TAILLE_LOT_DEPTS = 5;
  // Niveaux de classement demandés à Ticketmaster (classificationName).
  private static final Set<String> CLASSIFICATIONS_DEMANDEES =
      TicketmasterSource.CLASSIFICATIONS.stream()
          .map(Normalisation::normaliserTexte)
          .collect(Collectors.toUnmodifiableSet());

  private final List<SourceConcerts> sources;
  private final PersisterConcerts persisterConcerts;
  private final RecalculerMatchesService recalculerMatchesService;
  private final FetchRapportage rapportage;
  private final WorkerFetchCommun commun;

  /* package-private : instancié uniquement par Spring (même package). */
  FetchRegionExecutor(
      final List<SourceConcerts> sources,
      final PersisterConcerts persisterConcerts,
      final RecalculerMatchesService recalculerMatchesService,
      final FetchRapportage rapportage,
      final WorkerFetchCommun commun) {
    this.sources = sources;
    this.persisterConcerts = persisterConcerts;
    this.recalculerMatchesService = recalculerMatchesService;
    this.rapportage = rapportage;
    this.commun = commun;
  }

  /**
   * @param deptsCibles départements à retenter, ou {@code null} pour un cycle
   *     complet (tous les départements configurés)
   */
  /* package-private : appelé par WorkerFetchService (même package). */
  void executer(final List<String> deptsCibles) {
    final boolean retry = deptsCibles != null;
    LOG.info("fetch:region démarré{}", retry ? " (retry ciblé)" : "");
    rapportage
        .workerStatsService()
        .executerAvecStatsToleretErreur(
            LOG, "fetch:region", retry, () -> executerCycle(retry, deptsCibles));
  }

  private WorkerStatsService.ResultatJob executerCycle(
      final boolean retry, final List<String> deptsCibles) {
    // Quota Ticketmaster bas : seule cette source est suspendue, pas Eventim.
    final boolean ticketmasterAutorise = commun.obtenirGestionQuotaTM().cronAutorise();
    final List<SourceConcerts> actives =
        ticketmasterAutorise ? sources : WorkerFetchCommun.sansTicketmaster(sources);

    final List<String> deptsListe = retry ? deptsCibles : deptsConfigures();
    if (deptsListe.isEmpty()) {
      LOG.info("fetch:region — aucun département configuré");
      return WorkerStatsService.ResultatJob.succes(new ResultatPersistance(0, 0));
    }

    final ResultatPersistance resultat = traiterLots(deptsListe, actives);
    commun.sauvegarderQuota();
    recalculerMatchesService.recalculerMatches(null);
    rapportage.notificationDigestService().executerDigest("temps_reel");
    LOG.info("fetch:region terminé");
    return WorkerStatsService.ResultatJob.selonQuota(resultat, ticketmasterAutorise);
  }

  private List<String> deptsConfigures() {
    final List<String[]> allDepts =
        commun
            .obtenirJdbc()
            .query(
                "SELECT departements FROM user_config",
                Map.of(),
                (rs, _) -> (String[]) rs.getArray("departements").getArray());
    return new ArrayList<>(collecterTousLesDepts(allDepts));
  }

  private static Set<String> collecterTousLesDepts(final List<String[]> allDepts) {
    final Set<String> tousLesDepts = new LinkedHashSet<>();
    for (final String[] depts : allDepts) {
      if (depts != null) {
        for (final String d : depts) {
          if (d != null && !d.isBlank()) {
            tousLesDepts.add(d.trim());
          }
        }
      }
    }
    return tousLesDepts;
  }

  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private ResultatPersistance traiterLots(
      final List<String> deptsListe, final List<SourceConcerts> actives) {
    ResultatPersistance resultat = new ResultatPersistance(0, 0);
    final List<String> echecsLots = new ArrayList<>();
    final List<String> deptsEnEchec = new ArrayList<>();
    final int totalLots = (deptsListe.size() + TAILLE_LOT_DEPTS - 1) / TAILLE_LOT_DEPTS;
    for (int i = 0; i < deptsListe.size(); i += TAILLE_LOT_DEPTS) {
      final List<String> lotDepts =
          deptsListe.subList(i, Math.min(i + TAILLE_LOT_DEPTS, deptsListe.size()));
      try {
        final ResultatLotDepartements resultatLot = traiterLotDepartements(lotDepts, actives);
        resultat = WorkerFetchCommun.accumuler(resultat, resultatLot.persistance());
        if (resultatLot.sourceInjoignable()) {
          echecsLots.add("depts=" + lotDepts + " : panne réseau transitoire");
          deptsEnEchec.addAll(lotDepts);
        }
      } catch (PersistanceIncompleteException e) {
        // Le reste du lot est écrit : le rejouer ne ferait échouer que les
        // mêmes fiches.
        LOG.error("fetch:region lot {} partiellement persisté : {}", lotDepts, e.getMessage(), e);
        resultat = WorkerFetchCommun.accumuler(resultat, e.resultatPartiel());
        echecsLots.add("depts=" + lotDepts + " : " + e.getMessage());
      } catch (Exception e) {
        LOG.error("fetch:region lot {} échoué : {}", lotDepts, e.getMessage(), e);
        echecsLots.add("depts=" + lotDepts + " : " + e.getMessage());
        deptsEnEchec.addAll(lotDepts);
      }
    }
    commun.remonterEchecsLots("fetch:region", echecsLots, totalLots, deptsEnEchec);
    return resultat;
  }

  /**
   * Fetch, dédoublonnage et persistance d'un lot de départements, puis
   * absences des salles du lot, suivies ou non.
   * @param lotDepts sous-ensemble de départements
   * @param actives sources interrogées (Ticketmaster retiré si quota bas)
   * @return bilan du lot
   */
  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private ResultatLotDepartements traiterLotDepartements(
      final List<String> lotDepts, final List<SourceConcerts> actives) {
    final List<ConcertBrut> tous = new ArrayList<>();
    final Map<String, LocalDate> horizons = new HashMap<>();
    boolean sourceInjoignable = false;
    for (final SourceConcerts source : actives) {
      try {
        final ResultatRegion resultatSource = source.fetchRegionCouverte(lotDepts, null);
        tous.addAll(resultatSource.concerts());
        // Eventim n'est interrogé que pour deux catégories : un produit qui en
        // sort n'a pas disparu. Ses absences se comptent par lieu.
        if (resultatSource.horizon() != null && !"eventim".equals(source.nom())) {
          horizons.put(source.nom(), resultatSource.horizon());
        }
      } catch (Exception e) {
        LOG.warn("{} fetchRegion échoué depts={} : {}", source.nom(), lotDepts, e.getMessage());
        sourceInjoignable |= WorkerFetchCommun.estEchecReseauTransitoire(e);
      }
    }

    final List<ConcertFusionne> dedoublonnes = commun.resoudreEtDeduplicer(tous, LOG);
    LOG.info(
        "fetch:region depts={} bruts={} dédoublonnés={}",
        lotDepts.size(),
        tous.size(),
        dedoublonnes.size());

    final String debutLot = OffsetDateTime.now().toString();
    final ResultatPersistance resultat = persisterConcerts.persisterConcerts(dedoublonnes);
    rapportage.enregistreurLieuxEventim().enregistrer();
    rapportage.enregistreurLieuxEventim().signalerLieuxAbsents();
    // Un concert non revu faute de réponse d'une source n'est pas absent.
    if (!sourceInjoignable) {
      commun.mettreAJourAbsencesSalles(
          sallesConnuesDesDepartements(lotDepts),
          debutLot,
          horizons,
          classementsDemandesEtRenvoyes(tous, "ticketmaster"));
    }
    return new ResultatLotDepartements(resultat, sourceInjoignable);
  }

  // Un spectacle renvoyé pour une classification secondaire n'est pas demandé :
  // ses fiches ne gagnent pas d'absence.
  /* package-private : testé directement (même package). */
  static Set<String> classementsDemandesEtRenvoyes(
      final List<ConcertBrut> concerts, final String source) {
    return concerts.stream()
        .filter(c -> source.equals(c.source()))
        .map(ConcertBrut::classement)
        .filter(FetchRegionExecutor::estDemande)
        .map(Classement::cle)
        .collect(Collectors.toSet());
  }

  // Classement inconnu : dans le périmètre de la recherche qui l'a renvoyé.
  private static boolean estDemande(final Classement classement) {
    final List<String> niveaux =
        Stream.of(classement.classification(), classement.genre(), classement.sousGenre())
            .filter(Objects::nonNull)
            .map(Normalisation::normaliserTexte)
            .toList();
    return niveaux.isEmpty() || niveaux.stream().anyMatch(CLASSIFICATIONS_DEMANDEES::contains);
  }

  /**
   * Bilan d'un lot de départements.
   *
   * @param persistance bilan de persistance
   * @param sourceInjoignable {@code true} si une source n'a pas répondu
   */
  private record ResultatLotDepartements(
      ResultatPersistance persistance, boolean sourceInjoignable) {}

  /**
   * Salles déjà connues (concerts futurs déjà en base) pour un lot de
   * départements — inclut les salles non suivies.
   */
  private List<String> sallesConnuesDesDepartements(final List<String> depts) {
    return commun
        .obtenirJdbc()
        .queryForList(
            "SELECT DISTINCT salle_id::text FROM concerts"
                + " WHERE dept IN (:depts) AND salle_id IS NOT NULL AND date >= CURRENT_DATE",
            Map.of("depts", depts),
            String.class);
  }
}
