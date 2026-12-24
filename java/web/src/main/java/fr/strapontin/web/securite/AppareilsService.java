/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Gestion des sessions actives ("appareils") d'un utilisateur
 * (détail : CLAUDE.md, Authentification).
 * @since 2.7.8
 * @author Kwaite
 */
@Service
public class AppareilsService {

  private static final int LONGUEUR_MAX_AGENT = 512;
  private static final Logger LOG = LoggerFactory.getLogger(AppareilsService.class);
  private static final String CLE_USER_ID = "userId";

  private final NamedParameterJdbcTemplate jdbc;

  /**
   * @param jdbc accès JDBC
   */
  public AppareilsService(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Détecte un navigateur, un système ou un mode jamais vus pour le compte,
   * avant {@link #enregistrerAppareil} (sinon la ligne insérée fausse le test).
   * @param userId identifiant de l'utilisateur
   * @param userAgent en-tête {@code User-Agent}, peut être {@code null}
   * @param modeAffichage mode annoncé par le client, peut être {@code null}
   * @return {@code true} si un nouvel appareil est détecté
   */
  public boolean estNouvelAppareil(
      final String userId, final String userAgent, final String modeAffichage) {
    Objects.requireNonNull(userId);
    final String ua = borner(userAgent);
    try {
      final List<Map<String, Object>> connus =
          jdbc.queryForList(
              "SELECT user_agent, mode_affichage FROM appareils_connus WHERE user_id = :userId",
              Map.of(CLE_USER_ID, userId));
      if (connus.isEmpty()) {
        return false;
      }
      final NomAppareil courant = NomAppareil.depuis(ua, modeAffichage);
      boolean memeUserAgent = false;
      boolean memeAppareil = false;
      for (final Map<String, Object> ligne : connus) {
        final String uaConnu = (String) ligne.get("user_agent");
        memeUserAgent |= ua.equals(uaConnu);
        memeAppareil |= correspond(courant, uaConnu, (String) ligne.get("mode_affichage"), ua);
      }
      if (memeAppareil && !memeUserAgent) {
        LOG.info("appareil connu malgré un User-Agent différent (mise à jour) : {}", courant);
      }
      return !memeAppareil;
    } catch (DataAccessException e) {
      LOG.warn("échec de détection de nouvel appareil, ignoré : {}", e.getMessage());
      return false;
    }
  }

  // Un User-Agent illisible n'a pas d'identité : seule l'égalité exacte compte.
  private static boolean correspond(
      final NomAppareil courant, final String uaConnu, final String modeConnu, final String ua) {
    if (courant.illisible()) {
      return ua.equals(uaConnu);
    }
    return courant.memeAppareil(NomAppareil.depuis(uaConnu, modeConnu));
  }

  // Fourni par le client et indexé : borné, comme à la reprise en base.
  private static String borner(final String userAgent) {
    if (userAgent == null) {
      return "";
    }
    return userAgent.length() > LONGUEUR_MAX_AGENT
        ? userAgent.substring(0, LONGUEUR_MAX_AGENT)
        : userAgent;
  }

  // Vingt appareils suffisent à reconnaître les siens sans grossir sans borne.
  private void retenirAppareil(
      final String userId, final String userAgent, final String modeAffichage) {
    final Map<String, Object> appareil =
        Map.of(
            CLE_USER_ID,
            userId,
            "userAgent",
            borner(userAgent),
            "modeAffichage",
            NomAppareil.depuis(userAgent, modeAffichage).mode().name());
    jdbc.update(
        "INSERT INTO appareils_connus (user_id, user_agent, mode_affichage)"
            + " VALUES (:userId, :userAgent, :modeAffichage)"
            + " ON CONFLICT (user_id, user_agent, mode_affichage) DO UPDATE SET vu_le = now()",
        appareil);
    jdbc.update(
        """
        DELETE FROM appareils_connus
        WHERE user_id = :userId AND (user_agent, mode_affichage) NOT IN (
          SELECT user_agent, mode_affichage FROM appareils_connus
          WHERE user_id = :userId ORDER BY vu_le DESC LIMIT 20)
        """,
        appareil);
  }

  /**
   * Enregistre l'appareil d'une session déjà persistée (best-effort, ne fait
   * jamais échouer la requête appelante).
   * @param sessionId identifiant de session Spring Session
   * @param userId identifiant de l'utilisateur
   * @param userAgent en-tête {@code User-Agent}, peut être {@code null}
   * @param modeAffichage mode annoncé par le client, peut être {@code null}
   */
  public void enregistrerAppareil(
      final String sessionId,
      final String userId,
      final String userAgent,
      final String modeAffichage) {
    Objects.requireNonNull(sessionId, "sessionId");
    Objects.requireNonNull(userId);
    try {
      jdbc.update(
          "INSERT INTO session_appareils (session_id, user_id, user_agent, mode_affichage)"
              + " VALUES (:sessionId, :userId, :userAgent, :modeAffichage)"
              + " ON CONFLICT (session_id) DO NOTHING",
          Map.of(
              "sessionId",
              sessionId,
              CLE_USER_ID,
              userId,
              "userAgent",
              borner(userAgent),
              "modeAffichage",
              NomAppareil.depuis(userAgent, modeAffichage).mode().name()));
      retenirAppareil(userId, userAgent, modeAffichage);
    } catch (DataAccessException e) {
      LOG.warn("échec d'enregistrement de l'appareil pour la session, ignoré : {}", e.getMessage());
    }
  }

  /**
   * Liste les appareils (sessions actives), les plus récemment
   * actifs en tête.
   * @param userId identifiant de l'utilisateur
   * @param sessionIdCourante identifiant de la session courante
   *   (jamais exposé tel quel), pour marquer l'appareil utilisé
   * @return les appareils actifs
   */
  public List<AppareilDto> listerAppareils(final String userId, final String sessionIdCourante) {
    Objects.requireNonNull(userId);
    return jdbc.query(
        "SELECT sa.appareil_id AS appareil_id, sa.session_id AS session_id,"
            + "   s.CREATION_TIME AS creation_time, s.LAST_ACCESS_TIME AS last_access_time,"
            + "   sa.user_agent, sa.mode_affichage"
            + " FROM SPRING_SESSION s"
            + " JOIN session_appareils sa ON sa.session_id = s.SESSION_ID"
            + " WHERE sa.user_id = :userId"
            + " ORDER BY s.LAST_ACCESS_TIME DESC",
        Map.of(CLE_USER_ID, userId),
        (rs, _) ->
            new AppareilDto(
                rs.getObject("appareil_id", UUID.class).toString(),
                rs.getString("user_agent"),
                NomAppareil.depuis(rs.getString("user_agent"), rs.getString("mode_affichage"))
                    .libelle(),
                Instant.ofEpochMilli(rs.getLong("creation_time")),
                Instant.ofEpochMilli(rs.getLong("last_access_time")),
                rs.getString("session_id").equals(sessionIdCourante)));
  }

  /**
   * Révoque un appareil (supprime sa session) — n'agit que sur
   * les sessions de l'utilisateur demandeur.
   * @param userId identifiant de l'utilisateur demandeur
   * @param appareilId identifiant opaque de l'appareil à révoquer
   * @return {@code true} si une session a été supprimée
   */
  public boolean revoquerAppareil(final String userId, final String appareilId) {
    Objects.requireNonNull(appareilId, "appareilId");
    Objects.requireNonNull(userId);
    final int supprimees =
        jdbc.update(
            "DELETE FROM SPRING_SESSION WHERE SESSION_ID IN"
                + " (SELECT session_id FROM session_appareils"
                + "  WHERE CAST(appareil_id AS text) = :appareilId AND user_id = :userId)",
            Map.of("appareilId", appareilId, CLE_USER_ID, userId));
    return supprimees > 0;
  }

  /**
   * Appareil (session active) exposé côté client, identifiant
   * opaque sans rapport avec la session réelle.
   */
  public record AppareilDto(
      String appareilId,
      String userAgent,
      String nom,
      Instant creeLe,
      Instant derniereActivite,
      boolean sessionCourante) {}
}
