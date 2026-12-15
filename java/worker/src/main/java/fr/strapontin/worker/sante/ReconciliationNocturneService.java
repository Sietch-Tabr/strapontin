/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import fr.strapontin.worker.enrichissement.EnrichissementArtistesService;
import fr.strapontin.worker.enrichissement.EnrichissementSallesService;
import fr.strapontin.worker.persister.FusionSallesClePorteeService;
import fr.strapontin.worker.persister.FusionsNocturnes;
import fr.strapontin.worker.persister.ReconciliateurSalles;
import org.springframework.stereotype.Service;

/**
 * Orchestrateur du job nocturne de réconciliation des salles et artistes :
 * health-check TM, puis enrichissement Wikidata, OSM et Deezer. Les 13
 * collaborateurs sont des vérifications autonomes, sans regroupement naturel.
 *
 * @since 2.6.0
 * @author Kwaite
 */
@SuppressWarnings("PMD.ExcessiveParameterList")
@Service
public class ReconciliationNocturneService {

  private final EnrichissementSallesService enrichissementSalles;
  private final EnrichissementArtistesService enrichissementArtistes;
  private final CoherenceWikidataSalleService coherenceWikidataSalle;
  private final ReconciliateurSalles reconciliateurSalles;
  private final FusionSallesClePorteeService fusionSallesClePortee;
  private final FusionsNocturnes fusions;
  private final CoherenceMultiSalleService coherenceMultiSalle;
  private final SuggestionMotsGenericsService suggestionMotsGenerics;
  private final ControleIntegriteService controleIntegrite;
  private final HealthCheckArtistesTM healthCheckArtistesTM;
  private final HealthCheckSallesTM healthCheckSallesTM;
  private final CompleteurVillesSalles completeurVillesSalles;
  private final CouvertureDepartements couvertureDepartements;
  private final VerificationIdentifiantsEventim verificationIdentifiantsEventim;

  /**
   * Assemble les 14 collaborateurs autonomes du job nocturne (santé,
   * enrichissement, réconciliation, intégrité — voir Javadoc de classe).
   */
  public ReconciliationNocturneService(
      final EnrichissementSallesService enrichissementSalles,
      final EnrichissementArtistesService enrichissementArtistes,
      final CoherenceWikidataSalleService coherenceWikidataSalle,
      final ReconciliateurSalles reconciliateurSalles,
      final FusionSallesClePorteeService fusionSallesClePortee,
      final FusionsNocturnes fusions,
      final CoherenceMultiSalleService coherenceMultiSalle,
      final SuggestionMotsGenericsService suggestionMotsGenerics,
      final ControleIntegriteService controleIntegrite,
      final HealthCheckArtistesTM healthCheckArtistesTM,
      final HealthCheckSallesTM healthCheckSallesTM,
      final CompleteurVillesSalles completeurVillesSalles,
      final CouvertureDepartements couvertureDepartements,
      final VerificationIdentifiantsEventim verificationIdentifiantsEventim) {
    this.enrichissementSalles = enrichissementSalles;
    this.enrichissementArtistes = enrichissementArtistes;
    this.coherenceWikidataSalle = coherenceWikidataSalle;
    this.reconciliateurSalles = reconciliateurSalles;
    this.fusionSallesClePortee = fusionSallesClePortee;
    this.fusions = fusions;
    this.coherenceMultiSalle = coherenceMultiSalle;
    this.suggestionMotsGenerics = suggestionMotsGenerics;
    this.controleIntegrite = controleIntegrite;
    this.healthCheckArtistesTM = healthCheckArtistesTM;
    this.healthCheckSallesTM = healthCheckSallesTM;
    this.completeurVillesSalles = completeurVillesSalles;
    this.couvertureDepartements = couvertureDepartements;
    this.verificationIdentifiantsEventim = verificationIdentifiantsEventim;
  }

  /**
   * Exécute les deux phases du job nocturne — artistes avant salles (les
   * services publics interrogés pour les salles, plus lents, ne doivent
   * pas retarder un enrichissement indépendant).
   * @return bilan agrégé de l'exécution
   */
  public ResultatReconciliation executer() {
    final int[] bilanSalles = healthCheckSallesTM.verifier();
    healthCheckSallesTM.rattraperPositions();
    healthCheckArtistesTM.verifierVivacite();
    final int nomsIncoherentsTM = healthCheckArtistesTM.verifierNoms();
    healthCheckSallesTM.alerterLieuxEventimSuspects();
    verificationIdentifiantsEventim.verifier();
    // Avant l'enrichissement et les rapprochements : ils comparent villes et
    // départements.
    completeurVillesSalles.completer();
    final int enrichisArtistes = enrichissementArtistes.enrichir();
    final int enrichisSalles = enrichissementSalles.enrichir();
    final int incoherencesWikidata = coherenceWikidataSalle.verifier();
    final int typesWikidataInvalides = coherenceWikidataSalle.revaliderTypes();
    // Avant les contrôles de position : un écart n'est pas un mauvais élément.
    final int positionsRealignees = coherenceWikidataSalle.realignerPositions();
    coherenceWikidataSalle.signalerPositionsDivergentes();
    final int sallesOrphelinesResolues = reconciliateurSalles.retenterSallesOrphelines();
    // Avant la fusion par clé forte : une fiche périmée sur la mauvaise salle
    // la fausserait.
    final int fichesOrigineReportMarquees = fusions.marquerFichesDOrigineDesReports();
    final int fichesPerimeesFusionnees = fusions.fusionnerFichesPerimeesEtSeances();
    final int sallesFusionnees =
        fusionSallesClePortee.fusionnerMemesLieux(controleIntegrite.pairesMemeLieuFortes())
            + fusionSallesClePortee.fusionner();
    final int evenementsFusionnes = fichesPerimeesFusionnees + fusions.fusionnerEvenements();
    final int contaminationsSignalees = coherenceMultiSalle.detecterContamination();
    final int doublonsSignales = coherenceMultiSalle.detecterDoublons();
    couvertureDepartements.verifier();
    final int motsGenericsSuggeres = suggestionMotsGenerics.suggerer();
    final int integriteSignalements = controleIntegrite.verifier();
    // Après les contrôles : une salle mélangeant deux lieux y est signalée et
    // exclue.
    return new ResultatReconciliation(
        bilanSalles[0],
        bilanSalles[1],
        bilanSalles[2],
        enrichisSalles,
        enrichisArtistes,
        incoherencesWikidata,
        typesWikidataInvalides,
        nomsIncoherentsTM,
        sallesOrphelinesResolues,
        sallesFusionnees,
        evenementsFusionnes + fusions.fusionnerMemeCreneauDeuxSources(),
        fichesOrigineReportMarquees,
        positionsRealignees,
        contaminationsSignalees,
        doublonsSignales,
        motsGenericsSuggeres,
        integriteSignalements);
  }
}
