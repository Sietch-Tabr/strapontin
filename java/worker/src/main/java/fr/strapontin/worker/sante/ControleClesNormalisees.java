/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import fr.strapontin.core.Normalisation;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Clés normalisées dont la normalisation efface une lettre latine du nom
 * publié : le mot est coupé ou amputé (« b uf » pour « bœuf »), et deux
 * graphies d'un même titre ne se rapprochent plus.
 * @since 3.2.5
 * @author Kwaite
 */
final class ControleClesNormalisees {

  private static final String TYPE_SIGNALEMENT = "cle_normalisee_lettre_perdue";

  private final NamedParameterJdbcTemplate jdbc;
  private final PublicationAnomalies publication;

  /* package-private : instancié par ControleInvariantsDonnees. */
  ControleClesNormalisees(
      final NamedParameterJdbcTemplate jdbc, final SignalementMatchingService signalements) {
    this.jdbc = jdbc;
    this.publication = new PublicationAnomalies(signalements);
  }

  /**
   * @return nombre de fiches à venir dont le nom perd une lettre à la normalisation
   */
  /* package-private : appelé par ControleInvariantsDonnees. */
  int verifier() {
    return publication.publier(TYPE_SIGNALEMENT, "evenement", fichesALettrePerdue());
  }

  private Map<UUID, Map<String, Object>> fichesALettrePerdue() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT e.id, e.artiste_norm, o.artiste_brut
        FROM evenements e JOIN observations o ON o.evenement_id = e.id
        WHERE e.date >= CURRENT_DATE AND o.artiste_brut ~ '[^ -~]'
        """,
        Map.of(),
        rs -> {
          final String brut = rs.getString("artiste_brut");
          final String lettres = lettresPerdues(brut);
          if (!lettres.isEmpty()) {
            final Map<String, Object> details = new LinkedHashMap<>();
            details.put("artiste", brut);
            details.put("cle", rs.getString("artiste_norm"));
            details.put("lettres", lettres);
            anomalies.putIfAbsent(rs.getObject("id", UUID.class), details);
          }
        });
    return anomalies;
  }

  private static String lettresPerdues(final String nom) {
    final SortedSet<String> perdues = new TreeSet<>();
    nom.codePoints()
        .filter(Character::isLetter)
        .filter(point -> Character.UnicodeScript.of(point) == Character.UnicodeScript.LATIN)
        .mapToObj(Character::toString)
        .filter(lettre -> Normalisation.normaliserTexte(lettre).isEmpty())
        .forEach(perdues::add);
    return String.join("", perdues);
  }
}
