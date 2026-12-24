/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import fr.strapontin.core.ConfigCipher;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Accès aux données pour les utilisateurs ({@code users},
 * {@code accounts}) — SQL pur, aucune logique métier.
 * @since 2.1.0
 * @author Kwaite
 */
@Repository
public class UtilisateurRepository {

  /**
   * Supprime {@code :userId} et les invitations à son adresse, sauf dernier
   * administrateur permanent ; rend le nombre de comptes supprimés.
   */
  public static final String SUPPRIMER_SAUF_DERNIER_ADMIN =
      """
      WITH admins AS (
        SELECT id, revocation_admin_le, verrouille FROM users
        WHERE role = 'admin' ORDER BY id FOR UPDATE),
      supprime AS (
        DELETE FROM users
        WHERE id = :userId
          AND (role <> 'admin' OR EXISTS (
            SELECT 1 FROM admins
            WHERE id <> :userId AND revocation_admin_le IS NULL AND NOT verrouille))
        RETURNING email),
      invitations AS (
        DELETE FROM invitations_utilisateurs i USING supprime s
        WHERE lower(i.email) = lower(s.email))
      SELECT count(*) FROM supprime
      """;

  private static final Logger LOG = LoggerFactory.getLogger(UtilisateurRepository.class);
  private static final String CLE_USER_ID = "userId";

  private final NamedParameterJdbcTemplate jdbc;
  private final ConfigCipher cipher;

  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  UtilisateurRepository(
      final NamedParameterJdbcTemplate jdbc,
      @Value("${app.config.secret}") final String secretConfig,
      @Value("${app.config.secret-precedent:}") final String secretPrecedent) {
    this.jdbc = jdbc;
    this.cipher = new ConfigCipher(secretConfig, secretPrecedent);
  }

  /**
   * Lit email et pending_email depuis la base.
   *
   * @param userId identifiant de l'utilisateur
   * @return emails, ou {@link Optional#empty()} si l'utilisateur n'existe pas
   */
  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  Optional<EmailsUtilisateur> lireEmails(final String userId) {
    return jdbc
        .query(
            "SELECT email, pending_email FROM users WHERE id = :id",
            Map.of("id", userId),
            (rs, _) -> new EmailsUtilisateur(rs.getString("email"), rs.getString("pending_email")))
        .stream()
        .findFirst();
  }

  /**
   * Indique si la double authentification est active d'après la base : le
   * principal de la session garde la valeur de la connexion.
   *
   * @param userId identifiant de l'utilisateur
   * @return {@code true} si le TOTP est actif, sinon ou compte absent {@code false}
   */
  /* package-private : accès SQL réservé à UserController (même package). */
  boolean deuxFacteursActif(final String userId) {
    // Un compte supprimé entre-temps n'a pas de double authentification.
    return jdbc.queryForList(
            "SELECT two_factor_enabled FROM users WHERE id = :id",
            Map.of("id", userId),
            Boolean.class)
        .contains(Boolean.TRUE);
  }

  /**
   * Vérifie si un identifiant est déjà pris par un autre utilisateur.
   *
   * @param identifiant identifiant à vérifier (en minuscules)
   * @param userId identifiant de l'utilisateur courant (exclu)
   * @return {@code true} si l'identifiant est pris
   */
  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  boolean identifiantDejaUtilise(final String identifiant, final String userId) {
    return !jdbc.queryForList(
            "SELECT 1 FROM users WHERE lower(username) = :ident AND id != :userId",
            Map.of("ident", identifiant, CLE_USER_ID, userId),
            Integer.class)
        .isEmpty();
  }

  /**
   * Met à jour l'identifiant (username) (détail : CLAUDE.md,
   * Authentification — display_username) et fait suivre les sessions ouvertes
   * du compte dans la même instruction : une coupure ne laisse pas des sessions
   * sous l'ancien identifiant, que les révocations par identifiant ne trouvent plus.
   * @param userId identifiant de l'utilisateur
   * @param identifiant nouvel identifiant (déjà validé, minuscules)
   */
  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  void majIdentifiant(final String userId, final String identifiant) {
    jdbc.update(
        """
        WITH ancien AS (SELECT username FROM users WHERE id = :userId),
        maj AS (
          UPDATE users
          SET username = :ident,
              display_username = CASE WHEN display_username = username THEN :ident
                                       ELSE display_username END,
              updated_at = now()
          WHERE id = :userId
        )
        UPDATE SPRING_SESSION SET PRINCIPAL_NAME = :ident
        WHERE PRINCIPAL_NAME = (SELECT username FROM ancien)
        """,
        Map.of("ident", identifiant, CLE_USER_ID, userId));
  }

  /**
   * Lit l'identifiant courant du compte : celui de la session, figé à la connexion,
   * est périmé après un changement d'identifiant.
   * @param userId identifiant technique de l'utilisateur
   * @return l'identifiant, {@code null} si le compte n'existe plus
   */
  /* package-private : accès SQL réservé à UserController (même package). */
  String lireIdentifiant(final String userId) {
    return jdbc
        .queryForList(
            "SELECT username FROM users WHERE id = :id", Map.of("id", userId), String.class)
        .stream()
        .findFirst()
        .orElse(null);
  }

  /**
   * Met à jour le hash du mot de passe dans {@code accounts}.
   *
   * @param userId identifiant de l'utilisateur
   * @param nouveauHash hash bcrypt du nouveau mot de passe — ne lève pas un
   *     changement exigé après incident, réservé à la réinitialisation par
   *     email (seule preuve de possession du compte si le mot de passe a fui)
   */
  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  void changerMotDePasse(final String userId, final String nouveauHash) {
    jdbc.update(
        "UPDATE accounts SET password = :hash WHERE user_id = :userId AND provider_id ="
            + " 'credential'",
        Map.of("hash", nouveauHash, CLE_USER_ID, userId));
  }

  /**
   * @param userId identifiant de l'utilisateur
   * @return {@code true} si un nouveau mot de passe est exigé (communication
   *     d'incident)
   */
  /* package-private : accès SQL réservé à ParametresService (même package). */
  boolean estChangementMotDePasseExige(final String userId) {
    final List<Boolean> lignes =
        jdbc.queryForList(
            "SELECT changement_mdp_force_le IS NOT NULL FROM users WHERE id = :userId",
            Map.of(CLE_USER_ID, userId),
            Boolean.class);
    return !lignes.isEmpty() && Boolean.TRUE.equals(lignes.get(0));
  }

  /**
   * Active le TOTP en persistant le secret, chiffré (AES-256-GCM, même clé que
   * {@code app_config} ).
   *
   * @param userId identifiant de l'utilisateur
   * @param secret secret Base32 TOTP en clair
   */
  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  void activerTotp(final String userId, final String secret) {
    jdbc.update(
        "UPDATE users SET two_factor_secret = :secret, two_factor_enabled = true WHERE id = :id",
        Map.of("secret", cipher.chiffrer(secret), "id", userId));
  }

  /**
   * Retourne le secret TOTP stocké en base, déchiffré (détail :
   * CLAUDE.md, Sécurité admin/sessions).
   * @param userId identifiant de l'utilisateur
   * @return secret Base32 en clair, ou {@code null} si absent
   */
  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  // Frontière : l'échec est journalisé et l'appelant reçoit un repli.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  String lireSecretTotp(final String userId) {
    final List<String> lignes =
        jdbc.queryForList(
            "SELECT two_factor_secret FROM users WHERE id = :id",
            Map.of("id", userId),
            String.class);
    if (lignes.isEmpty()) {
      return null;
    }
    final String brut = lignes.get(0);
    try {
      return cipher.dechiffrer(brut);
    } catch (RuntimeException e) {
      // Refus, jamais de repli sur la valeur brute : un secret en clair est
      // chiffré au démarrage, un secret illisible signale un mauvais secret.
      LOG.error("Secret TOTP illisible pour l'utilisateur {}", userId);
      return null;
    }
  }

  /**
   * Désactive le TOTP (efface le secret).
   *
   * @param userId identifiant de l'utilisateur
   */
  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  void desactiverTotp(final String userId) {
    jdbc.update(
        "UPDATE users SET two_factor_secret = NULL, two_factor_enabled = false WHERE id = :id",
        Map.of("id", userId));
  }

  /**
   * Supprime un utilisateur, sauf le seul administrateur (verrouillé dans la même
   * instruction, donc sûr face à deux suppressions simultanées).
   * @param userId identifiant de l'utilisateur
   * @return vrai si le compte a été supprimé
   */
  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  boolean supprimerSaufDernierAdmin(final String userId) {
    final Integer supprimes =
        jdbc.queryForObject(
            SUPPRIMER_SAUF_DERNIER_ADMIN, Map.of(CLE_USER_ID, userId), Integer.class);
    return supprimes != null && supprimes > 0;
  }

  /**
   * Compte les concerts non vus/masqués pour un artiste suivi
   * (badge "nouveau" de navigation).
   * @param userId identifiant de l'utilisateur
   * @return nombre de concerts non vus pour les artistes suivis
   */
  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  int compterNouveauxMatchesArtistes(final String userId) {
    final Integer count =
        jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM user_matches um
            JOIN concerts c ON c.id = um.concert_id
            WHERE um.user_id = :userId
              AND um.vu_le IS NULL
              AND um.masque_le IS NULL
              AND EXISTS (
                SELECT 1 FROM user_artistes ua
                WHERE ua.user_id = :userId
                  AND (c.artiste_id = ua.artiste_id OR EXISTS (SELECT 1 FROM evenement_artistes ea WHERE ea.evenement_id = c.id AND ea.artiste_id = ua.artiste_id))
              )
            """,
            Map.of(CLE_USER_ID, userId),
            Integer.class);
    return count != null ? count : 0;
  }

  /**
   * Données email lues depuis la base (utilisées pour construire
   * {@link ProfilUtilisateur} ).
   */
  /* package-private : accès SQL réservé à ParametresService/UserController
   * (même package). */
  record EmailsUtilisateur(String email, String pendingEmail) {}
}
