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
 * principal) : renommage, suppression et plafond de sessions simultanées.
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
   * Fait suivre les sessions ouvertes d'un compte renommé : sans cela, les
   * révocations par identifiant ne les retrouveraient plus.
   * @param ancien identifiant avant renommage
   * @param nouveau identifiant après renommage
   */
  public void renommer(final String ancien, final String nouveau) {
    Objects.requireNonNull(ancien, "ancien");
    Objects.requireNonNull(nouveau, "nouveau");
    jdbc.update(
        "UPDATE SPRING_SESSION SET PRINCIPAL_NAME = :nouveau WHERE PRINCIPAL_NAME = :ancien",
        Map.of("ancien", ancien, "nouveau", nouveau));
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
   * @param identifiant identifiant du compte
   */
  public void limiter(final String identifiant) {
    Objects.requireNonNull(identifiant, "identifiant");
    jdbc.update(
        """
        DELETE FROM SPRING_SESSION WHERE PRIMARY_ID IN (
          SELECT PRIMARY_ID FROM SPRING_SESSION WHERE PRINCIPAL_NAME = :identifiant
          ORDER BY CREATION_TIME DESC OFFSET :max)
        """,
        Map.of(CLE_IDENTIFIANT, identifiant, "max", MAX_SESSIONS - 1));
  }
}
