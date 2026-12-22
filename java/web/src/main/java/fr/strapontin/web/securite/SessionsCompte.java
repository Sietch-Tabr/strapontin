/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Gestion des sessions d'un compte, repérées par l'identifiant (nom de
 * principal) : suppression et plafond de sessions simultanées.
 * @since 3.2.3
 * @author Kwaite
 */
@Component
public class SessionsCompte {

  /** Sessions simultanées maximales par compte. */
  public static final int MAX_SESSIONS = 10;

  private static final String CLE_IDENTIFIANT = "identifiant";

  private final NamedParameterJdbcTemplate jdbc;

  /**
   * @param jdbc accès aux tables de Spring Session
   */
  public SessionsCompte(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Supprime toutes les sessions d'un compte, sur tous ses appareils.
   * @param identifiant identifiant du compte
   */
  public void supprimerToutes(final String identifiant) {
    Objects.requireNonNull(identifiant, "identifiant");
    jdbc.update(
        "DELETE FROM SPRING_SESSION WHERE PRINCIPAL_NAME = :identifiant",
        Map.of(CLE_IDENTIFIANT, identifiant));
  }

  /**
   * Ne garde que les sessions les plus récentes d'un compte, de sorte que la
   * session en cours d'ouverture porte leur nombre à {@link #MAX_SESSIONS} :
   * Spring Session ne l'écrit qu'en fin de réponse, elle n'est pas comptée ici.
   * Les sessions en attente du second facteur ne comptent pas et restent.
   * @param identifiant identifiant du compte
   */
  public void limiter(final String identifiant) {
    Objects.requireNonNull(identifiant, "identifiant");
    jdbc.update(
        """
        DELETE FROM SPRING_SESSION WHERE PRIMARY_ID IN (
          SELECT s.PRIMARY_ID FROM SPRING_SESSION s WHERE s.PRINCIPAL_NAME = :identifiant
            AND NOT EXISTS (SELECT 1 FROM SPRING_SESSION_ATTRIBUTES a
              WHERE a.SESSION_PRIMARY_ID = s.PRIMARY_ID AND a.ATTRIBUTE_NAME = 'TOTP_EN_ATTENTE')
          ORDER BY s.CREATION_TIME DESC OFFSET :max)
        """,
        Map.of(CLE_IDENTIFIANT, identifiant, "max", MAX_SESSIONS - 1));
  }
}
