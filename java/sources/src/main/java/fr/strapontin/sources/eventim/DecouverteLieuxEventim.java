/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.sources.ReponseIncompleteException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.ResourceAccessException;

/**
 * Lieux de théâtre et d'humour d'une région encore inconnus : la liste des
 * lieux coûte une requête par zone, puis seuls les inconnus sont lus en entier.
 * Une fois enregistrés, la collecte par lieu les entretient.
 * @since 3.2.9
 * @author Kwaite
 */
final class DecouverteLieuxEventim {

  // Lues par lieu seulement : trop de séances pour être relues par région.
  private static final List<String> CATEGORIES = List.of("Théâtre", "Humour");

  private static final Logger LOG = LoggerFactory.getLogger(DecouverteLieuxEventim.class);
  private static final Duration RELECTURE = Duration.ofDays(7);
  private static final String PREFIXE = "eventim:";

  private final EventimLieuxFetcher fetcher;
  // Homonymes d'autres départements : ville partagée, jamais à enregistrer ici.
  private final Set<String> horsDepartements = ConcurrentHashMap.newKeySet();
  // Sans séance retenue, un lieu reste inconnu : à ne pas relire sans cesse.
  private final Map<String, Instant> sansSeance = new ConcurrentHashMap<>();
  private final Queue<LieuEventim> decouverts = new ConcurrentLinkedQueue<>();

  /* package-private : instancié par LieuxEventim. */
  DecouverteLieuxEventim(final EventimLieuxFetcher fetcher) {
    this.fetcher = Objects.requireNonNull(fetcher, "fetcher");
  }

  /**
   * @param villes villes interrogées
   * @param depts départements retenus
   * @param connus libellés des lieux déjà enregistrés
   * @return séances des lieux inconnus ; une panne réseau arrête la découverte
   *     sans perdre celles déjà lues
   */
  /* package-private : appelé par LieuxEventim. */
  List<ConcertBrut> decouvrir(
      final List<String> villes, final Set<String> depts, final Set<String> connus) {
    final List<ConcertBrut> concerts = new ArrayList<>();
    try {
      for (final String libelle : fetcher.listerLieux(villes, depts, CATEGORIES)) {
        if (!connus.contains(libelle) && aLire(cle(libelle, depts))) {
          concerts.addAll(lire(libelle, depts));
        }
      }
    } catch (ResourceAccessException e) {
      LOG.warn("Eventim : découverte des lieux interrompue : {}", e.getMessage());
    }
    return concerts;
  }

  /**
   * @return lieux lus depuis le dernier prélèvement, d'identifiant {@code null}
   *     si aucune séance n'en a été tirée
   */
  /* package-private : appelé par LieuxEventim. */
  List<LieuEventim> prelever() {
    final List<LieuEventim> lieux = new ArrayList<>();
    for (LieuEventim lieu = decouverts.poll(); lieu != null; lieu = decouverts.poll()) {
      lieux.add(lieu);
    }
    return lieux;
  }

  private boolean aLire(final String cle) {
    final Instant lu = sansSeance.get(cle);
    return !horsDepartements.contains(cle)
        && (lu == null || lu.isBefore(Instant.now().minus(RELECTURE)));
  }

  private List<ConcertBrut> lire(final String libelle, final Set<String> depts) {
    final List<ConcertBrut> recus = seances(libelle, depts);
    final List<ConcertBrut> retenus =
        recus.stream().filter(c -> c.dept() != null && depts.contains(c.dept())).toList();
    if (retenus.isEmpty()
        && !recus.isEmpty()
        && recus.stream().map(ConcertBrut::dept).allMatch(Objects::nonNull)) {
      horsDepartements.add(cle(libelle, depts));
      return retenus;
    }
    decouverts.add(new LieuEventim(identifiant(retenus), libelle, null, null, null));
    LOG.info("Eventim : lieu inconnu « {} », {} séance(s)", libelle, retenus.size());
    return retenus;
  }

  // Une réponse incomplète ne prouve pas l'absence de séance.
  private List<ConcertBrut> seances(final String libelle, final Set<String> depts) {
    try {
      final List<ConcertBrut> recus = fetcher.fetchLieu(libelle);
      if (recus.stream().noneMatch(c -> c.dept() != null && depts.contains(c.dept()))) {
        sansSeance.put(cle(libelle, depts), Instant.now());
      }
      return recus;
    } catch (ReponseIncompleteException e) {
      LOG.warn("{} : réponse incomplète", e.getMessage());
      return e.concertsRecus();
    }
  }

  private static String identifiant(final List<ConcertBrut> concerts) {
    return concerts.stream()
        .map(ConcertBrut::salleSourceId)
        .filter(id -> id != null && id.startsWith(PREFIXE))
        .map(id -> id.substring(PREFIXE.length()))
        .findFirst()
        .orElse(null);
  }

  private static String cle(final String libelle, final Set<String> depts) {
    return Map.entry(libelle, Set.copyOf(depts)).toString();
  }
}
