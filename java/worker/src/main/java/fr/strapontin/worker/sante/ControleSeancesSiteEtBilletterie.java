/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import fr.strapontin.worker.persister.PairesSiteBilletterie;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Séance du site d'une salle et séance d'une billetterie au même créneau, sans
 * indice suffisant pour les réunir ni les distinguer : un administrateur
 * tranche. Une paire que la fusion nocturne réunit n'est pas signalée.
 * @since 3.2.9
 * @author Kwaite
 */
final class ControleSeancesSiteEtBilletterie {

  private final PairesSiteBilletterie paires;
  private final PublicationAnomalies publication;

  /* package-private : instancié par ControleInvariantsComplementaires. */
  ControleSeancesSiteEtBilletterie(
      final NamedParameterJdbcTemplate jdbc, final PublicationAnomalies publication) {
    this.paires = new PairesSiteBilletterie(jdbc);
    this.publication = publication;
  }

  /**
   * @return nombre de fiches signalées
   */
  /* package-private : appelé par ControleInvariantsComplementaires. */
  int verifier() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    for (final PairesSiteBilletterie.Paire paire : paires.lister()) {
      if (paire.verdict() == PairesSiteBilletterie.Verdict.INDECISE) {
        final Map<String, Object> details = new LinkedHashMap<>();
        details.put("salle", paire.salle());
        details.put("date", paire.date());
        details.put("heure", paire.heure());
        details.put("intitules", paire.titreSite() + " / " + paire.titreBilletterie());
        details.put("jumeau", paire.billetterie().toString());
        anomalies.put(paire.site(), details);
      }
    }
    return publication.publier("seance_site_et_billetterie", "evenement", anomalies);
  }
}
