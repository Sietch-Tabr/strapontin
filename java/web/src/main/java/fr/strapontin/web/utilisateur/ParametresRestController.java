/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import static fr.strapontin.web.ControllerUtils.erreur;

import fr.strapontin.web.config.ConfigService;
import fr.strapontin.web.securite.LimiteurDebit;
import fr.strapontin.web.securite.ReportPrincipal;
import fr.strapontin.web.securite.UtilisateurDetails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints REST pour les paramètres utilisateur non couverts
 * par les contrôleurs existants (changement email, compteurs).
 * @since 2.2.0
 * @author Kwaite
 */
@RestController
@RequestMapping("/api/parametres")
public class ParametresRestController {

  private final FindByIndexNameSessionRepository<? extends Session> sessions;

  private static final int MAX_CHANGEMENTS_PAR_COMPTE_PAR_HEURE = 3;
  private static final int MAX_CONFIRMATIONS_PAR_DESTINATAIRE_PAR_JOUR = 2;

  private final ParametresService parametresService;
  private final ConfigService configService;
  private final ReauthentificationCompte reauthentification;
  // Le destinataire peut être un tiers : la limite par adresse protège sa boîte
  // quel que soit le compte.
  private final LimiteurDebit changementsParCompte =
      new LimiteurDebit(
          MAX_CHANGEMENTS_PAR_COMPTE_PAR_HEURE, Duration.ofHours(1), Duration.ofHours(2), 10_000);
  private final LimiteurDebit confirmationsParDestinataire =
      new LimiteurDebit(
          MAX_CONFIRMATIONS_PAR_DESTINATAIRE_PAR_JOUR,
          Duration.ofDays(1),
          Duration.ofDays(2),
          10_000);

  /**
   * @param parametresService service métier des paramètres
   * @param configService service de configuration pour lire PUBLIC_BASE_URL
   * @param reauthentification ré-authentification avant le changement
   */
  public ParametresRestController(
      final ParametresService parametresService,
      final ConfigService configService,
      final ReauthentificationCompte reauthentification,
      final FindByIndexNameSessionRepository<? extends Session> sessions) {
    this.sessions = sessions;
    this.reauthentification = reauthentification;
    this.parametresService = parametresService;
    this.configService = configService;
  }

  /**
   * Retourne les compteurs d'artistes et de salles pour l'utilisateur courant.
   *
   * @param auth contexte d'authentification
   * @return {@code {nbArtistes, nbSalles}}
   */
  @GetMapping("/stats")
  public ResponseEntity<Map<String, Object>> stats(final Authentication auth) {
    return ResponseEntity.ok(parametresService.stats(utilisateur(auth).id()));
  }

  /**
   * Déclenche un flux de confirmation pour un changement d'adresse email,
   * appliqué après validation du lien (24h) via {@link #confirmerEmail} ; 429
   * au-delà de 3 demandes par heure par compte ou de 2 par jour par adresse.
   * @param corps corps JSON avec {@code email} (nouvelle adresse)
   * @param auth contexte d'authentification
   * @return 200 {@code {succes: true}} ou 400/429/503 {@code {erreur}}
   */
  @PostMapping("/email-change")
  public ResponseEntity<Map<String, Object>> emailChange(
      @Valid @RequestBody final RequeteEmailChange corps, final Authentication auth) {
    final UtilisateurDetails details = utilisateur(auth);
    reauthentification.exiger(details, corps.motDePasse(), corps.codeTotp());
    final String emailNorm = corps.email().strip().toLowerCase(Locale.ROOT);
    if (emailNorm.equalsIgnoreCase(details.email())) {
      return erreur(400, "Cette adresse est déjà votre adresse email actuelle.");
    }
    if (!parametresService.emailDisponible()) {
      return erreur(
          503, "L'envoi d'email n'est pas configuré. Impossible de confirmer le changement.");
    }
    final Optional<String> baseUrl = resoudreBaseUrl();
    if (baseUrl.isEmpty()) {
      return erreur(
          503, "L'envoi d'email n'est pas configuré. Impossible de confirmer le changement.");
    }

    if (!changementsParCompte.autoriser(details.id())
        || !confirmationsParDestinataire.autoriser(emailNorm)) {
      return erreur(429, "Trop de demandes de changement d'adresse. Réessayez plus tard.");
    }
    if (parametresService.envoiImpossible()) {
      return erreur(503, "L'envoi d'email est momentanément impossible. Réessayez plus tard.");
    }
    // Même réponse que pour une adresse libre : aucun compte n'est révélé.
    if (parametresService.emailDejaUtilise(emailNorm, details.id())) {
      parametresService.noterDemandeSansSuite(details.id(), emailNorm);
      return ResponseEntity.ok(Map.of("succes", true));
    }

    parametresService.demanderChangementEmail(details, emailNorm, baseUrl.get());
    return ResponseEntity.ok(Map.of("succes", true));
  }

  /**
   * Confirme le changement d'email via le token envoyé par
   * email — utilisateur connecté requis (session active).
   * @param token le token de confirmation (paramètre URL)
   * @param auth contexte d'authentification
   * @return redirect 302 vers /parametres (succès ou erreur)
   */
  @GetMapping("/confirmer-email")
  public ResponseEntity<Void> confirmerEmail(
      @RequestParam(required = false) final String token,
      final Authentication auth,
      final HttpServletRequest requete) {
    final UtilisateurDetails details = utilisateur(auth);
    final String userIdAuthentifie = details.id();
    final ParametresService.ResultatConfirmation resultat =
        parametresService.confirmerEmail(token, userIdAuthentifie);
    if (resultat.statut() == ParametresService.ResultatConfirmation.Statut.OK) {
      reporterAdresse(details, requete.getSession(false));
    }
    final String redirection =
        switch (resultat.statut()) {
          case OK -> "/parametres?succes=email-confirme#compte";
          case LIEN_INVALIDE -> "/parametres?erreur=lien-invalide#compte";
          case LIEN_EXPIRE -> "/parametres?erreur=lien-expire#compte";
          case MAUVAIS_UTILISATEUR -> "/parametres?erreur=lien-invalide#compte";
          case AUCUN_CHANGEMENT -> "/parametres?erreur=aucun-changement-email#compte";
          case EMAIL_DEJA_UTILISE -> "/parametres?erreur=email-deja-utilise#compte";
        };
    return ResponseEntity.status(302).location(URI.create(redirection)).build();
  }

  private void reporterAdresse(final UtilisateurDetails details, final HttpSession session) {
    parametresService
        .compteActuel(details.id())
        .ifPresent(compte ->
            ReportPrincipal.reporter(
                sessions,
                new UtilisateurDetails(
                    details.id(),
                    compte.identifiant(),
                    compte.email(),
                    details.motDePasse(),
                    details.role(),
                    details.twoFactorActif(),
                    details.doitChangerCredentials(),
                    details.verrouille()),
                session));
  }

  private static UtilisateurDetails utilisateur(final Authentication auth) {
    return (UtilisateurDetails) auth.getPrincipal();
  }

  /**
   * Résout l'URL de base pour le lien de confirmation envoyé
   * par email (détail : CLAUDE.md, Sécurité admin/sessions —
   * Host Header Injection).
   * @return l'URL configurée, vide si PUBLIC_BASE_URL absente
   */
  private Optional<String> resoudreBaseUrl() {
    return configService.lireConfig("PUBLIC_BASE_URL").filter(s -> !s.isBlank());
  }
}
