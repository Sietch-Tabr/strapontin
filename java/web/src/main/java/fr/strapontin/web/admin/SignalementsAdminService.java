/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import fr.strapontin.web.Pagination;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Vue unifiée des signalements de matching : la lire, écarter un signalement
 * avec un motif, revenir sur une décision.
 * @since 2.9.0
 * @author Kwaite
 */
@Service
public class SignalementsAdminService {

  private static final int TAILLE_PAGE = 50;

  private final NamedParameterJdbcTemplate jdbc;
  private final SignalementsRepository repository;
  private final RecommandationsSignalement recommandations;
  private final DecisionsSignalement decisions;
  private final FermetureSignalementsCorriges fermeture;

  /* package-private : instancié par Spring et les tests du package. */
  SignalementsAdminService(
      final NamedParameterJdbcTemplate jdbc,
      final SignalementsRepository repository,
      final RecommandationsSignalement recommandations,
      final DecisionsSignalement decisions,
      final FermetureSignalementsCorriges fermeture) {
    this.jdbc = jdbc;
    this.repository = repository;
    this.recommandations = recommandations;
    this.decisions = decisions;
    this.fermeture = fermeture;
  }

  /**
   * Page de signalements, du plus récent au plus ancien ; ceux dont la donnée
   * a été corrigée ailleurs sont refermés avant la lecture.
   * @param vue partie de l'onglet demandée
   * @param page numéro de page (0-indexé)
   * @return page de signalements, avec le nombre de chaque vue
   */
  @Transactional
  public ReponseSignalements lister(final VueSignalements vue, final int page) {
    Objects.requireNonNull(vue);
    fermeture.fermer();
    final int pageNum = Pagination.numeroBorne(page);
    final List<EntreeSignalement> lus = repository.lister(vue, TAILLE_PAGE, pageNum);
    final ReponseSignalements.Totaux totaux = repository.totaux();
    final long total = totaux.total(vue);
    return new ReponseSignalements(
        vue == VueSignalements.A_TRAITER ? recommandations.ajouter(lus) : lus,
        pageNum,
        Math.max(1, (int) Math.ceil((double) total / TAILLE_PAGE)),
        total,
        totaux,
        CatalogueSignalements.tous());
  }

  /**
   * Écarte un signalement sans corriger la donnée : il n'est plus signalé.
   * Pour un département sans concert, l'absence de couverture est reconnue.
   * @param id identifiant du signalement
   * @param motif raison donnée par l'administrateur
   * @return {@code false} si le signalement est inconnu, déjà traité, ou se
   *     referme seul
   */
  @Transactional
  public boolean ecarter(final long id, final String motif) {
    Objects.requireNonNull(motif);
    final Optional<SignalementActif> lu =
        decisions
            .lire(id)
            .filter(s -> ActionsSignalement.permet(s.type(), ActionsSignalement.ECARTER));
    if (lu.isEmpty()) {
      return false;
    }
    final String departement = lu.get().detail("departement");
    String avant = null;
    if ("departement_sans_concert".equals(lu.get().type()) && departement != null) {
      avant = decisions.etat(Map.of("departement", departement));
      jdbc.update(
          "UPDATE couverture_departements SET couverture_connue_le = now() WHERE dept = :dept",
          Map.of("dept", departement));
    }
    decisions.clore(lu.get(), DecisionsSignalement.ECARTEE, motif.strip(), avant);
    return true;
  }

  /**
   * Revient sur une décision : la donnée retrouve son état d'avant et le
   * signalement redevient actif.
   * @param id identifiant du signalement traité
   * @return {@code false} si aucune décision ne porte cet identifiant
   */
  @Transactional
  public boolean annulerDecision(final long id) {
    return decisions.annuler(id);
  }
}
