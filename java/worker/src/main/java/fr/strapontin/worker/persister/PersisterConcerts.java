/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.core.ConcertFusionne;
import fr.strapontin.core.Normalisation;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orchestrateur de persistance des concerts dédoublonnés par lots de 500
 * (délègue à {@link ReconciliateurSalles}/{@link ReconciliateurArtistes}/
 * {@link PersisteurConcertsDb}) — pipeline détaillé : CLAUDE.md,
 * Dédoublonnage inter-sources.
 * @since 2.0.0
 * @author Kwaite
 */
@Service
public class PersisterConcerts {

  private static final Logger LOG = LoggerFactory.getLogger(PersisterConcerts.class);

  private static final int TAILLE_LOT = 500;

  private final PersisteurConcertsDb db;
  private final ReconciliateurSalles reconciliateurSalles;
  private final ReconciliateurArtistes reconciliateurArtistes;
  private final RepliMappingSalle repliMappingSalle;
  private final RafraichissementObservationsAbsorbees rafraichissementObservations;
  private PersisterConcerts self;

  /**
   * @param db service de persistance SQL
   * @param reconciliateurSalles réconciliation des salles
   * @param reconciliateurArtistes réconciliation des artistes
   * @param repliMappingSalle repli d'un mapping salle_sources absent ou incohérent
   * @param rafraichissementObservations observations absorbées par dédoublonnage
   */
  public PersisterConcerts(
      final PersisteurConcertsDb db,
      final ReconciliateurSalles reconciliateurSalles,
      final ReconciliateurArtistes reconciliateurArtistes,
      final RepliMappingSalle repliMappingSalle,
      final RafraichissementObservationsAbsorbees rafraichissementObservations) {
    this.db = db;
    this.reconciliateurSalles = reconciliateurSalles;
    this.reconciliateurArtistes = reconciliateurArtistes;
    this.repliMappingSalle = repliMappingSalle;
    this.rafraichissementObservations = rafraichissementObservations;
  }

  /**
   * Injection par setter (pas par constructeur, évite l'auto-référence à la
   * construction) — {@link #persisterLotTransactionnel} passe par le proxy
   * AOP Spring, commit par sous-lot plutôt qu'une transaction unique.
   * @param self référence proxifiée de ce bean ({@code @Lazy})
   */
  @Autowired
  public void setSelf(@Lazy final PersisterConcerts self) {
    this.self = self;
  }

  /**
   * Vérifie si deux noms de salle normalisés désignent la même salle.
   *
   * @param nomA premier nom normalisé
   * @param nomB deuxième nom normalisé
   * @return {@code true} si les salles sont considérées identiques
   * @see ReconciliateurSalles#estDoublonSalle
   */
  public static boolean estDoublonSalle(final String nomA, final String nomB) {
    return ReconciliateurSalles.estDoublonSalle(nomA, nomB);
  }

  /**
   * Vérifie si deux noms d'artiste normalisés désignent le même artiste.
   *
   * @param nomA premier nom normalisé
   * @param nomB deuxième nom normalisé
   * @return {@code true} si les artistes sont considérés identiques
   * @see ReconciliateurArtistes#estDoublonArtiste
   */
  public static boolean estDoublonArtiste(final String nomA, final String nomB) {
    return ReconciliateurArtistes.estDoublonArtiste(nomA, nomB);
  }

  /**
   * Calcule le coefficient de Jaccard sur les tokens des deux chaînes.
   *
   * @param nomA première chaîne normalisée
   * @param nomB deuxième chaîne normalisée
   * @return coefficient de Jaccard entre 0.0 et 1.0
   * @see ReconciliateurSalles#jaccardTokens
   */
  public static double jaccardTokens(final String nomA, final String nomB) {
    return ReconciliateurSalles.jaccardTokens(nomA, nomB);
  }

  /**
   * equalsIgnoreCase ne convient pas ici : le test porte sur chaque nom
   * lui-même (déjà entièrement majuscule ou non), pas sur une comparaison
   * insensible à la casse entre deux chaînes distinctes.
   */
  private static int scoreArtisteSalle(final String artiste, final String salle) {
    final int artisteDiacr =
        Normalizer.normalize(artiste, Normalizer.Form.NFD).length() - artiste.length();
    final int salleDiacr =
        Normalizer.normalize(salle, Normalizer.Form.NFD).length() - salle.length();
    final int artisteCasseMixte = artiste.equals(artiste.toUpperCase(Locale.ROOT)) ? 0 : 5;
    final int salleCasseMixte = salle.equals(salle.toUpperCase(Locale.ROOT)) ? 0 : 1;
    return artisteDiacr * 10 + artisteCasseMixte + salleDiacr + salleCasseMixte;
  }

  /**
   * Dédoublonne par clé de conflit {@code (artiste_norm, date, heure,
   * salle_norm)} — deux concerts avec heures différentes le même jour sont
   * distincts, sans heure sont fusionnés ; garde la version au meilleur
   * score (diacritiques/casse mixte préférés).
   * @param liste concerts issus du dédoublonnage
   * @return liste sans doublons, les observations absorbées conservées
   */
  public static List<ConcertFusionne> deduplicerParCleConflit(final List<ConcertFusionne> liste) {
    final Map<String, ConcertFusionne> parCle = new LinkedHashMap<>();
    for (final ConcertFusionne fusionne : liste) {
      final ConcertBrut concert = fusionne.concert();
      final String cle =
          Normalisation.normaliserTexte(concert.artiste())
              + "|"
              + concert.date()
              + "|"
              + (concert.heure() != null ? concert.heure() : "")
              + "|"
              + Normalisation.normaliserTexte(concert.salle());
      final ConcertFusionne existant = parCle.get(cle);
      if (existant == null) {
        parCle.put(cle, fusionne);
      } else if (scoreArtisteSalle(concert.artiste(), concert.salle())
          > scoreArtisteSalle(existant.concert().artiste(), existant.concert().salle())) {
        parCle.put(cle, fusionne.avecObservationsDe(existant));
      } else {
        parCle.put(cle, existant.avecObservationsDe(fusionne));
      }
    }
    return new ArrayList<>(parCle.values());
  }

  /**
   * Dédoublonne un lot réconcilié par {@code (artisteNorm, date, heure,
   * salleId)} — la contrainte {@code uq_evenements} porte sur {@code
   * salle_id} ; deux noms résolus au même identifiant conflicteraient
   * sinon. Après {@link ReconciliateurSalles#raccrocherSallesParNomNorm}.
   * @param lot valeurs après réconciliation complète des salles
   * @return lot sans doublons, les observations absorbées conservées
   */
  public static List<ValeurConcert> deduplicerLotReconcilie(final List<ValeurConcert> lot) {
    final Map<String, ValeurConcert> parCle = new LinkedHashMap<>();
    for (final ValeurConcert v : lot) {
      final String salleId = v.salleId() != null ? v.salleId().toString() : v.salleNorm();
      final String cle =
          v.artisteNorm()
              + "|"
              + v.date()
              + "|"
              + (v.heure() != null ? v.heure() : "")
              + "|"
              + salleId;
      final ValeurConcert existant = parCle.get(cle);
      if (existant == null) {
        parCle.put(cle, v);
      } else if (scoreArtisteSalle(v.artiste(), v.salle())
          > scoreArtisteSalle(existant.artiste(), existant.salle())) {
        parCle.put(cle, v.avecObservationsDe(existant));
      } else {
        parCle.put(cle, existant.avecObservationsDe(v));
      }
    }
    return new ArrayList<>(parCle.values());
  }

  /**
   * Résout les UUIDs internes depuis les identifiants sources préfixés
   * (upsert des salles TM absentes de {@code salle_sources}, repli flou
   * ou lookup {@code nom_norm} si aucun identifiant source n'est résolu) —
   * détail : CLAUDE.md, Dédoublonnage inter-sources.
   * @param concerts valeurs normalisées avant upsert
   * @return liste enrichie avec les UUIDs résolus
   */
  private List<ValeurConcert> resoudreIdentitesSources(final List<ValeurConcert> concerts) {
    final Map<String, UUID> cachesSalles = db.resoudreUuidsParSource(concerts, "salle");
    db.reprendreIdentifiantsEventimHistoriques(concerts, cachesSalles);
    final Map<String, UUID> cachesArtistes = db.resoudreUuidsParSource(concerts, "artiste");
    // Calculé avant absorberRenommagesSalles : un mapping incohérent ne doit
    // pas renommer la mauvaise salle avant validation géographique.
    final Map<UUID, String> deptsConnus = resoudreDeptsConnusSallesMappees(concerts, cachesSalles);
    reconciliateurSalles.absorberRenommagesSalles(concerts, cachesSalles, deptsConnus);
    upsertSallesSourcesManquantes(concerts, cachesSalles);

    final Map<String, UUID> cachesSallesParNom =
        repliMappingSalle.resoudreSallesParNomFallback(concerts, cachesSalles, deptsConnus);

    final List<ValeurConcert> resolus =
        appliquerResolutionUuids(
            concerts, cachesSalles, cachesArtistes, cachesSallesParNom, deptsConnus);
    db.enregistrerPositions(concerts, cachesSalles);

    return reconciliateurArtistes.resoudreArtisteParNomNorm(resolus);
  }

  private void upsertSallesSourcesManquantes(
      final List<ValeurConcert> concerts, final Map<String, UUID> cachesSalles) {
    for (final ValeurConcert c : concerts) {
      if (c.salleSourceId() != null && cachesSalles.get(c.salleSourceId()) == null) {
        final UUID uuid = reconciliateurSalles.upsertSalleSource(c);
        if (uuid != null) {
          cachesSalles.put(c.salleSourceId(), uuid);
        }
      }
    }
  }

  private Map<UUID, String> resoudreDeptsConnusSallesMappees(
      final List<ValeurConcert> concerts, final Map<String, UUID> cachesSalles) {
    final Set<UUID> sallesMappees =
        concerts.stream()
            .filter(c -> c.salleSourceId() != null)
            .map(c -> cachesSalles.get(c.salleSourceId()))
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    return reconciliateurSalles.deptsConnus(sallesMappees);
  }

  private List<ValeurConcert> appliquerResolutionUuids(
      final List<ValeurConcert> concerts,
      final Map<String, UUID> cachesSalles,
      final Map<String, UUID> cachesArtistes,
      final Map<String, UUID> cachesSallesParNom,
      final Map<UUID, String> deptsConnus) {
    return concerts.stream()
        .map(
            c -> {
              final UUID salleMappee =
                  c.salleSourceId() != null ? cachesSalles.get(c.salleSourceId()) : null;
              final UUID salleId =
                  c.salleSourceId() != null
                          && !mappingSalleIncoherent(salleMappee, c.dept(), deptsConnus)
                      ? salleMappee
                      : cachesSallesParNom.get(c.salleNorm());
              final UUID artisteId =
                  c.artisteSourceId() != null ? cachesArtistes.get(c.artisteSourceId()) : null;
              if (salleId == null && artisteId == null) {
                return c;
              }
              return c.avecUuids(
                  salleId != null ? salleId : c.salleId(),
                  artisteId != null ? artisteId : c.artisteId());
            })
        .toList();
  }

  /**
   * Indique si un mapping {@code salle_sources} réutilisé contredit le
   * département déjà connu de la salle qu'il désigne.
   * @param salleMappee salle résolue via le mapping, ou null si non résolue
   * @param deptEntrant département du concert entrant, ou null si inconnu
   * @param deptsConnus départements connus par salle (cf. deptsConnus)
   * @return {@code true} si le mapping doit être écarté
   */
  /* package-private : réutilisé par ReconciliationNomsSalles (même garde-fou,
   * même package) pour ne pas renommer une salle sur un mapping incohérent. */
  static boolean mappingSalleIncoherent(
      final UUID salleMappee, final String deptEntrant, final Map<UUID, String> deptsConnus) {
    if (salleMappee == null || deptEntrant == null) {
      return false;
    }
    final String deptConnu = deptsConnus.get(salleMappee);
    return deptConnu != null && !deptConnu.equals(deptEntrant);
  }

  /**
   * Résultat de la persistance d'un lot de concerts.
   *
   * @param nbInseres nombre de concerts insérés
   * @param nbMisAJour nombre de concerts mis à jour
   */
  public record ResultatPersistance(int nbInseres, int nbMisAJour) {}

  /**
   * Persiste les concerts par upsert, en sous-lots de {@value #TAILLE_LOT}
   * chacun dans sa transaction ; un sous-lot en échec est repris fiche par fiche.
   * @param liste concerts à persister
   * @return résultat avec nombre d'insertions et de mises à jour
   * @throws PersistanceIncompleteException si une fiche n'a pas pu être
   *     persistée (le bilan des fiches écrites est porté par l'exception)
   */
  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public ResultatPersistance persisterConcerts(final List<ConcertFusionne> liste) {
    Objects.requireNonNull(liste, "liste");
    if (liste.isEmpty()) {
      return new ResultatPersistance(0, 0);
    }

    final List<ConcertFusionne> listeFiltree =
        filtrerConcertsAPersister(deduplicerParCleConflit(liste));

    final int[] totaux = new int[2];
    final List<ConcertFusionne> fichesEnEchec = new ArrayList<>();
    final List<RuntimeException> causes = new ArrayList<>();

    for (int debut = 0; debut < listeFiltree.size(); debut += TAILLE_LOT) {
      final List<ConcertFusionne> lot =
          listeFiltree.subList(debut, Math.min(debut + TAILLE_LOT, listeFiltree.size()));
      try {
        cumuler(totaux, self.persisterLotTransactionnel(lot));
      } catch (RuntimeException e) {
        // Une fiche fautive ne doit pas faire perdre le reste du sous-lot ni les suivants.
        LOG.warn(
            "sous-lot de {} concert(s) en échec, reprise fiche par fiche : {}",
            lot.size(),
            e.getMessage(),
            e);
        reprendreFicheParFiche(lot, totaux, fichesEnEchec, causes);
      }
    }

    final ResultatPersistance resultat = new ResultatPersistance(totaux[0], totaux[1]);
    LOG.info(
        "concerts persistés total={} inserts={} updates={} fichesEnEchec={}",
        totaux[0] + totaux[1],
        totaux[0],
        totaux[1],
        fichesEnEchec.size());
    if (!fichesEnEchec.isEmpty()) {
      final ConcertBrut premiere = fichesEnEchec.getFirst().concert();
      throw new PersistanceIncompleteException(
          resultat,
          fichesEnEchec.size(),
          fichesEnEchec.size()
              + " fiche(s) non persistée(s), première : artiste="
              + premiere.artiste()
              + " date="
              + premiere.date()
              + " url="
              + premiere.url()
              + " : "
              + causes.getFirst().getMessage(),
          causes.getFirst());
    }
    return resultat;
  }

  private static void cumuler(final int[] totaux, final ResultatPersistance resultatLot) {
    totaux[0] += resultatLot.nbInseres();
    totaux[1] += resultatLot.nbMisAJour();
  }

  // Chaque fiche a sa transaction : seules celles qui échouent sont écartées.
  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void reprendreFicheParFiche(
      final List<ConcertFusionne> lot,
      final int[] totaux,
      final List<ConcertFusionne> fichesEnEchec,
      final List<RuntimeException> causes) {
    for (final ConcertFusionne fusionne : lot) {
      final ConcertBrut fiche = fusionne.concert();
      try {
        cumuler(totaux, self.persisterLotTransactionnel(List.of(fusionne)));
      } catch (RuntimeException e) {
        LOG.error(
            "fiche non persistée source={} artiste={} date={} url={}",
            fiche.source(),
            fiche.artiste(),
            fiche.date(),
            fiche.url(),
            e);
        fichesEnEchec.add(fusionne);
        causes.add(e);
      }
    }
  }

  private List<ConcertFusionne> filtrerConcertsAPersister(final List<ConcertFusionne> apresDedup) {
    final LocalDate aujourdHui = LocalDate.now();
    return apresDedup.stream()
        .filter(
            fusionne -> {
              final ConcertBrut concert = fusionne.concert();
              // Une source peut dater un produit sans séance réelle (billet à validité
              // longue, visite) : un événement déjà passé n'est jamais ingéré.
              if (estDejaPasse(concert, aujourdHui)) {
                LOG.info(
                    "concert ignoré — date déjà passée source={} artiste={} date={} url={}",
                    concert.source(),
                    concert.artiste(),
                    concert.date(),
                    concert.url());
                return false;
              }
              if (Normalisation.normaliserTexte(concert.artiste()).isBlank()) {
                LOG.warn(
                    "concert rejeté — artiste_norm vide artiste={} date={} salle={}",
                    concert.artiste(),
                    concert.date(),
                    concert.salle());
                return false;
              }
              return true;
            })
        .toList();
  }

  private static boolean estDejaPasse(final ConcertBrut concert, final LocalDate aujourdHui) {
    try {
      return LocalDate.parse(concert.date()).isBefore(aujourdHui);
    } catch (DateTimeParseException e) {
      return false;
    }
  }

  /**
   * Partie transactionnelle et isolée d'un sous-lot de
   * {@link #persisterConcerts} .
   *
   * @param lot sous-lot de concerts fusionnés (au plus {@value #TAILLE_LOT} )
   * @return résultat du sous-lot
   */
  @Transactional
  /* package-private : requis pour l'auto-invocation via le proxy self
   * (transaction dédiée par lot). */
  ResultatPersistance persisterLotTransactionnel(final List<ConcertFusionne> lot) {
    final List<ValeurConcert> valeursBrutes = lot.stream().map(ValeurConcert::depuis).toList();

    List<ValeurConcert> valeurs = resoudreIdentitesSources(valeursBrutes);
    valeurs = db.resoudreParUrl(valeurs);
    reconciliateurArtistes.corrigerParUrl(valeurs);
    db.alignerHeureReportTM(valeurs);
    valeurs = reconciliateurSalles.reconcilierSalles(valeurs);
    valeurs = reconciliateurArtistes.reconcilierArtistes(valeurs);
    // Deuxième passe salle : couvre le cas où artiste_norm et salle_norm
    // varient simultanément.
    valeurs = reconciliateurSalles.reconcilierSalles(valeurs);
    valeurs = reconciliateurSalles.raccrocherSallesParNomNorm(valeurs);
    valeurs = deduplicerLotReconcilie(valeurs);

    final ResultatPersistance resultat = db.upsertLot(valeurs);
    valeurs.forEach(rafraichissementObservations::rafraichir);
    return resultat;
  }
}
