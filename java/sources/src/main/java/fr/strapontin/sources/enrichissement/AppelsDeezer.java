/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import fr.strapontin.core.CadenceurAppels;
import fr.strapontin.sources.http.CadenceurAppelsMemoire;
import fr.strapontin.sources.http.TypesJson;
import java.util.Map;
import org.springframework.web.client.RestClient;

/**
 * Appels à l'API Deezer, sous une cadence commune : la limite de débit vaut
 * pour l'adresse du serveur, quels que soient les jobs qui l'interrogent.
 * @since 3.2.9
 * @author Kwaite
 */
final class AppelsDeezer {

  // Deezer accepte 50 requêtes par 5 secondes.
  private static final long DELAI_MIN_ENTRE_APPELS_MS = 110;
  private static final int CODE_DEBIT_DEPASSE = 4;
  private static final CadenceurAppels CADENCEUR =
      new CadenceurAppelsMemoire(DELAI_MIN_ENTRE_APPELS_MS);

  private AppelsDeezer() {}

  /**
   * @param restClient client HTTP à utiliser
   * @param gabarit adresse, variables entre accolades
   * @param variable valeur de la variable du gabarit
   * @return corps de la réponse, {@code null} s'il est vide
   * @throws IllegalStateException si Deezer refuse l'appel pour débit dépassé
   */
  /* package-private : appelé par les clients Deezer (même package). */
  static Map<String, Object> lire(
      final RestClient restClient, final String gabarit, final String variable) {
    CADENCEUR.attendre();
    final Map<String, Object> corps =
        restClient.get().uri(gabarit, variable).retrieve().body(TypesJson.TABLE);
    // Deezer annonce ses refus dans le corps d'une réponse 200.
    if (corps != null
        && corps.get("error") instanceof Map<?, ?> erreur
        && erreur.get("code") instanceof Number code
        && code.intValue() == CODE_DEBIT_DEPASSE) {
      throw new IllegalStateException("limite de débit Deezer atteinte");
    }
    return corps;
  }
}
