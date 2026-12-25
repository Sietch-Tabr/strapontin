/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Accès aux données de la table {@code verifications} (tokens
 * reset MDP et invitation) — SQL pur, aucune logique métier.
 * @since 2.1.0
 * @author Kwaite
 */
@Repository
public class VerificationRepository {

  private static final String CLE_EMAIL = "email";

  private final NamedParameterJdbcTemplate jdbc;

  /**
   * @param jdbc accès JDBC
   */
  public VerificationRepository(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Vérifie si un email correspond à un utilisateur existant.
   *
   * @param email adresse email (normalisée)
   * @return {@code true} si un utilisateur existe avec cet email
   */
  public boolean utilisateurExistePourEmail(final String email) {
    Objects.requireNonNull(email);
    return !jdbc.queryForList(
            "SELECT id FROM users WHERE email = :email", Map.of(CLE_EMAIL, email), String.class)
        .isEmpty();
  }

  /**
   * @param email adresse déjà normalisée (minuscules)
   * @return l'identifiant de connexion du compte de cette adresse, s'il existe
   */
  public Optional<String> identifiantPourEmail(final String email) {
    Objects.requireNonNull(email);
    return jdbc
        .queryForList(
            "SELECT username FROM users WHERE lower(email) = :email AND username IS NOT NULL"
                + " ORDER BY username LIMIT 1",
            Map.of(CLE_EMAIL, email),
            String.class)
        .stream()
        .findFirst();
  }

  /**
   * @param email adresse du compte
   * @return {@code true} si le compte de cette adresse n'a jamais été activé
   */
  public boolean compteEnAttenteActivation(final String email) {
    Objects.requireNonNull(email);
    return !jdbc.queryForList(
            "SELECT 1 FROM users WHERE lower(email) = lower(:email) AND must_change_credentials",
            Map.of(CLE_EMAIL, email),
            Integer.class)
        .isEmpty();
  }

  /**
   * Supprime les entrées de vérification pour un identifiant donné.
   *
   * @param identifiant préfixe/identifiant de la vérification (ex. {@code
   *     "reset:user@example.com"})
   */
  public void supprimerParIdentifiant(final String identifiant) {
    Objects.requireNonNull(identifiant);
    jdbc.update(
        "DELETE FROM verifications WHERE identifier = :prefixe", Map.of("prefixe", identifiant));
  }

  /**
   * Insère une entrée de vérification.
   *
   * @param id identifiant UUID
   * @param identifiant contexte (ex. {@code "reset:email"}, {@code "invite:email"})
   * @param tokenHash hash SHA-256 du token
   * @param expiresAt date d'expiration
   */
  public void inserer(
      final String id, final String identifiant, final String tokenHash, final Instant expiresAt) {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(identifiant);
    Objects.requireNonNull(tokenHash);
    jdbc.update(
        """
        INSERT INTO verifications (id, identifier, value, expires_at, created_at, updated_at)
        VALUES (:id, :identifier, :value, :expiresAt, now(), now())
        """,
        Map.of(
            "id", id,
            "identifier", identifiant,
            "value", tokenHash,
            "expiresAt", Timestamp.from(expiresAt)));
  }

  /**
   * Cherche l'identifiant associé à un token hash non expiré.
   *
   * @param tokenHash hash SHA-256 du token
   * @return l'identifiant (ex. {@code "reset:email"} ), ou
   *     {@link Optional#empty()} si invalide/expiré
   */
  public Optional<String> lireIdentifiantParTokenHash(final String tokenHash) {
    Objects.requireNonNull(tokenHash);
    final List<String> lignes =
        jdbc.queryForList(
            // Verrou tenu jusqu'à la fin de la transaction : un lien ne sert qu'une fois.
            "SELECT identifier FROM verifications WHERE value = :tokenHash AND expires_at > NOW()"
                + " FOR UPDATE",
            Map.of("tokenHash", tokenHash),
            String.class);
    return lignes.isEmpty() ? Optional.empty() : Optional.of(lignes.get(0));
  }

  /**
   * Supprime une entrée de vérification par hash de token.
   *
   * @param tokenHash hash SHA-256 du token
   */
  public void supprimerParTokenHash(final String tokenHash) {
    Objects.requireNonNull(tokenHash);
    jdbc.update(
        "DELETE FROM verifications WHERE value = :tokenHash", Map.of("tokenHash", tokenHash));
  }

  /**
   * Met à jour le mot de passe dans {@code accounts} par email utilisateur.
   *
   * @param email email de l'utilisateur
   * @param hash nouveau hash bcrypt
   */
  public void majMotDePasseParEmail(final String email, final String hash) {
    Objects.requireNonNull(email);
    Objects.requireNonNull(hash, "hash");
    jdbc.update(
        """
        UPDATE accounts SET password = :hash, updated_at = NOW()
        WHERE user_id = (SELECT id FROM users WHERE email = :email)
        """,
        Map.of("hash", hash, CLE_EMAIL, email));
    jdbc.update(
        "UPDATE users SET changement_mdp_force_le = NULL WHERE email = :email",
        Map.of(CLE_EMAIL, email));
  }

  /**
   * Lève le flag {@code must_change_credentials} pour un utilisateur par email.
   *
   * @param email email de l'utilisateur
   */
  public void majMustChangeFalseParEmail(final String email) {
    Objects.requireNonNull(email);
    jdbc.update(
        "UPDATE users SET must_change_credentials = false, updated_at = NOW() WHERE email = :email",
        Map.of(CLE_EMAIL, email));
  }

  /**
   * Définit l'identifiant et désactive {@code
   * must_change_credentials} par email (détail : CLAUDE.md,
   * Authentification).
   * @param email email de l'utilisateur
   * @param identifiant nouvel identifiant (déjà normalisé)
   */
  public void majUsernameEtActiverParEmail(final String email, final String identifiant) {
    Objects.requireNonNull(email);
    Objects.requireNonNull(identifiant);
    jdbc.update(
        """
        UPDATE users
        SET username = :ident,
            display_username = CASE WHEN display_username = username THEN :ident
                                     ELSE display_username END,
            must_change_credentials = false, updated_at = NOW()
        WHERE lower(email) = lower(:email)
        """,
        Map.of("ident", identifiant, CLE_EMAIL, email));
  }

  /**
   * Retourne le nom de connexion (username) d'un utilisateur à partir de son
   * email.
   *
   * @param email email de l'utilisateur (normalisé)
   * @return le username, ou {@link Optional#empty()} si l'utilisateur n'existe
   *     pas ou n'a pas de username
   */
  public Optional<String> lireUsernameParEmail(final String email) {
    Objects.requireNonNull(email);
    final List<String> lignes =
        jdbc.queryForList(
            "SELECT username FROM users WHERE lower(email) = lower(:email)",
            Map.of(CLE_EMAIL, email),
            String.class);
    return lignes.isEmpty() || lignes.get(0) == null
        ? Optional.empty()
        : Optional.of(lignes.get(0));
  }

  /**
   * Vérifie si un identifiant est déjà pris par un autre utilisateur (exclusion
   * par email).
   *
   * @param identifiant identifiant à vérifier (en minuscules)
   * @param email email de l'utilisateur courant (exclu)
   * @return {@code true} si l'identifiant est pris
   */
  public boolean identifiantDejaUtiliseParEmail(final String identifiant, final String email) {
    Objects.requireNonNull(email);
    Objects.requireNonNull(identifiant);
    return !jdbc.queryForList(
            "SELECT 1 FROM users WHERE lower(username) = :ident AND lower(email) != lower(:email)",
            Map.of("ident", identifiant, CLE_EMAIL, email),
            Integer.class)
        .isEmpty();
  }

  /* package-private : appelé par AuthService (même package). */
  void oublierAppareils(final String email) {
    jdbc.update(
        "DELETE FROM appareils_connus WHERE user_id IN"
            + " (SELECT id FROM users WHERE lower(email) = lower(:email))",
        Map.of("email", email));
  }
}
