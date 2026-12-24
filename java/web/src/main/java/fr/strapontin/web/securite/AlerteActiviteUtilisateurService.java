/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import fr.strapontin.core.EmpreinteJournal;
import fr.strapontin.web.email.EmailServiceSecurite;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Alertes proactives à l'utilisateur sur une activité suspecte détectée
 * sur son propre compte (nouvel appareil, échecs de connexion répétés) —
 * distinct d'{@link fr.strapontin.web.email.EmailAlerteService}, qui
 * alerte l'admin, pas l'utilisateur concerné.
 * @since 3.0.0
 * @author Kwaite
 */
@Service
public class AlerteActiviteUtilisateurService {

  private static final String CLE_IDENTIFIANT = "identifiant";
  private static final Logger LOG = LoggerFactory.getLogger(AlerteActiviteUtilisateurService.class);

  private final NamedParameterJdbcTemplate jdbc;
  private final EmailServiceSecurite emailServiceSecurite;
  // Au plus une alerte par compte et par jour : un tiers ne doit pas
  // pouvoir inonder la victime.
  private final LimiteurDebit limiteurAlertes =
      new LimiteurDebit(1, Duration.ofHours(24), Duration.ofHours(24), 10_000);

  /**
   * @param jdbc accès JDBC
   * @param emailServiceSecurite service d'envoi des alertes de sécurité utilisateur
   */
  public AlerteActiviteUtilisateurService(
      final NamedParameterJdbcTemplate jdbc, final EmailServiceSecurite emailServiceSecurite) {
    this.jdbc = jdbc;
    this.emailServiceSecurite = emailServiceSecurite;
  }

  /**
   * Notifie l'utilisateur d'une connexion depuis un appareil jamais vu.
   *
   * @param email l'adresse email de l'utilisateur
   * @param userAgent l'en-tête {@code User-Agent} du nouvel appareil
   * @param modeAffichage mode annoncé par le client, peut être {@code null}
   */
  public void notifierNouvelAppareil(
      final String email, final String userAgent, final String modeAffichage) {
    if (email == null || email.isBlank()) {
      return;
    }
    final NomAppareil appareil = NomAppareil.depuis(userAgent, modeAffichage);
    emailServiceSecurite.envoyerAlerteNouvelAppareil(email, userAgent, appareil.libelle());
    LOG.info(
        "Alerte nouvel appareil envoyée : emailHash={} appareil={}",
        EmpreinteJournal.empreinteDe(email),
        appareil.libelle());
  }

  /**
   * @param identifiant identifiant saisi, casse indifférente
   * @return vrai si un compte porte cet identifiant
   */
  public boolean compteExiste(final String identifiant) {
    Objects.requireNonNull(identifiant, "identifiant");
    return !jdbc.queryForList(
            "SELECT 1 FROM users WHERE lower(username) = lower(:identifiant)",
            Map.of(CLE_IDENTIFIANT, identifiant))
        .isEmpty();
  }

  /**
   * Notifie l'utilisateur d'une rafale d'échecs de connexion, au plus une fois
   * par compte et par 24 heures.
   *
   * @param identifiant l'identifiant ciblé par les échecs
   * @param tentatives nombre d'échecs ayant déclenché l'alerte
   * @param minutes durée de la fenêtre dans laquelle ils se sont produits
   */
  public void notifierEchecsConnexionRepetes(
      final String identifiant, final int tentatives, final int minutes) {
    Objects.requireNonNull(identifiant, CLE_IDENTIFIANT);
    final String cle = identifiant.strip().toLowerCase(Locale.ROOT);
    final List<Map<String, Object>> cible =
        jdbc.queryForList(
            "SELECT email FROM users WHERE lower(username) = lower(:identifiant)",
            Map.of(CLE_IDENTIFIANT, identifiant));
    // Un identifiant inconnu ne crée pas de clé : un flot d'identifiants forgés
    // n'évince pas les clés des vrais comptes.
    if (cible.isEmpty() || !limiteurAlertes.autoriser(cle)) {
      return;
    }
    final String email = (String) cible.get(0).get("email");
    // Un envoi manqué ne doit pas faire taire l'alerte pendant 24 h.
    if (!emailServiceSecurite.envoyerAlerteEchecsConnexion(email, tentatives, minutes)) {
      limiteurAlertes.oublier(cle);
      return;
    }
    LOG.info(
        "Alerte échecs de connexion répétés envoyée : identifiantHash={}",
        EmpreinteJournal.empreinteDe(identifiant));
  }
}
