/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import fr.strapontin.web.admin.LogAdminService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.apache.catalina.connector.ClientAbortException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Gestionnaire centralisé des exceptions pour tous les contrôleurs REST —
 * retourne systématiquement {@code {"erreur": "..."}}. L'ordre de résolution
 * Spring choisit automatiquement le handler le plus spécifique ; les erreurs
 * 500 sont aussi consignées dans {@code logs_admin} (source {@code web}).
 * @since 2.1.0
 * @author Kwaite
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);
  private static final String CLE_ERREUR = "erreur";

  private final LogAdminService logAdminService;

  /**
   * @param logAdminService journalisation des erreurs 500
   */
  public GlobalExceptionHandler(final LogAdminService logAdminService) {
    this.logAdminService = logAdminService;
  }

  /**
   * Retourne le code HTTP porté par l'exception et son message.
   *
   * @param ex l'exception métier
   * @return {@code {"erreur": "message"}} avec le code HTTP de l'exception
   */
  @ExceptionHandler(ErreurMetier.class)
  public ResponseEntity<Map<String, Object>> gererErreurMetier(final ErreurMetier ex) {
    Objects.requireNonNull(ex, "ex");
    return ResponseEntity.status(ex.getStatus()).body(Map.of(CLE_ERREUR, ex.getMessage()));
  }

  /**
   * Retourne 409 avec le message de l'exception.
   *
   * @param ex l'exception de conflit métier
   * @return {@code {"erreur": "message"}}
   */
  @ExceptionHandler(RessourceDejaExistante.class)
  @ResponseStatus(HttpStatus.CONFLICT)
  public Map<String, Object> gererRessourceDejaExistante(final RessourceDejaExistante ex) {
    Objects.requireNonNull(ex, "ex");
    return Map.of(CLE_ERREUR, ex.getMessage());
  }

  /**
   * Convertit une erreur de validation Bean Validation en réponse 400.
   *
   * @param ex l'exception de validation
   * @return {@code {"erreur": "premier message de champ"}} ou message générique
   */
  @ExceptionHandler(MethodArgumentNotValidException.class)
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  public Map<String, Object> gererValidation(final MethodArgumentNotValidException ex) {
    Objects.requireNonNull(ex, "ex");
    final String message =
        ex.getBindingResult().getFieldErrors().stream()
            .map(FieldError::getDefaultMessage)
            .findFirst()
            .orElse("Données invalides.");
    return Map.of(CLE_ERREUR, message);
  }

  /**
   * Retourne 400 pour un corps de requête illisible (JSON malformé, champ
   * obligatoire absent ou de mauvais type).
   *
   * @param ex l'exception de lecture du corps
   * @return {@code {"erreur": "Requête invalide."}}
   */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  public Map<String, Object> gererCorpsIllisible(final HttpMessageNotReadableException ex) {
    Objects.requireNonNull(ex, "ex");
    LOG.debug("Corps de requête illisible : {}", ex.getMessage());
    return Map.of(CLE_ERREUR, "Requête invalide.");
  }

  /**
   * Retourne 400 pour un paramètre de chemin ou de requête mal formé (UUID,
   * nombre).
   *
   * @param ex l'échec de conversion
   * @return {@code {"erreur": "Requête invalide."}}
   */
  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  public Map<String, Object> gererParametreInvalide(final MethodArgumentTypeMismatchException ex) {
    Objects.requireNonNull(ex, "ex");
    LOG.debug("Paramètre mal formé : {}", ex.getName());
    return Map.of(CLE_ERREUR, "Requête invalide.");
  }

  /**
   * Retourne 400 pour un paramètre, un en-tête ou une partie obligatoire absents.
   *
   * @param ex l'exception de liaison de la requête
   * @return {@code {"erreur": "Requête incomplète."}}
   */
  @ExceptionHandler({
    ServletRequestBindingException.class,
    MissingServletRequestPartException.class
  })
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  public Map<String, Object> gererRequeteIncomplete(final Exception ex) {
    Objects.requireNonNull(ex, "ex");
    LOG.info("Requête incomplète : {}", ex.getClass().getSimpleName());
    return Map.of(CLE_ERREUR, "Requête incomplète.");
  }

  /**
   * Retourne 415 pour un {@code Content-Type} non pris en charge.
   *
   * @param ex l'exception de négociation de contenu
   * @return {@code {"erreur": "Type de contenu non pris en charge."}}
   */
  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  @ResponseStatus(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
  public Map<String, Object> gererTypeDeContenu(final HttpMediaTypeNotSupportedException ex) {
    Objects.requireNonNull(ex, "ex");
    LOG.debug("Type de contenu refusé : {}", ex.getContentType());
    return Map.of(CLE_ERREUR, "Type de contenu non pris en charge.");
  }

  /**
   * Client déconnecté pendant l'envoi de la réponse : rien à répondre ni à
   * signaler (la réponse, parfois une image, ne peut plus recevoir de JSON).
   *
   * @param ex l'exception de connexion interrompue (Tomcat, ou celle de Spring
   *     qui l'enveloppe pour une réponse asynchrone)
   */
  @ExceptionHandler({ClientAbortException.class, AsyncRequestNotUsableException.class})
  public void gererClientDeconnecte(final Exception ex) {
    Objects.requireNonNull(ex, "ex");
    LOG.debug("Connexion interrompue par le client : {}", ex.getMessage());
  }

  /**
   * Retourne 409 en cas de violation de contrainte d'unicité en base.
   *
   * @param ex l'exception de doublon
   * @return {@code {"erreur": "Cette ressource existe déjà."}}
   */
  @ExceptionHandler(DuplicateKeyException.class)
  @ResponseStatus(HttpStatus.CONFLICT)
  public Map<String, Object> gererDoublon(final DuplicateKeyException ex) {
    Objects.requireNonNull(ex, "ex");
    LOG.debug("Contrainte d'unicité violée : {}", ex.getMessage());
    return Map.of(CLE_ERREUR, "Cette ressource existe déjà.");
  }

  /**
   * Retourne 404 pour les ressources statiques introuvables (favicon, etc.).
   *
   * @param ex l'exception de ressource absente
   * @return {@code {"erreur": "Ressource introuvable."}}
   */
  @ExceptionHandler(NoResourceFoundException.class)
  @ResponseStatus(HttpStatus.NOT_FOUND)
  public Map<String, Object> gererRessourceIntrouvable(final NoResourceFoundException ex) {
    return Map.of(CLE_ERREUR, "Ressource introuvable.");
  }

  /**
   * Retourne 405 pour les méthodes HTTP non supportées sur un endpoint.
   *
   * @param ex l'exception de méthode non supportée
   * @return {@code {"erreur": "Méthode non supportée."}}
   */
  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
  public Map<String, Object> gererMethodeNonSupportee(
      final HttpRequestMethodNotSupportedException ex) {
    return Map.of(CLE_ERREUR, "Méthode non supportée.");
  }

  /**
   * Retourne 403 quand le mot de passe est correct mais qu'un nouveau mot de
   * passe est exigé : il ne se définit que par réinitialisation par email.
   *
   * @param ex l'exception levée après vérification du mot de passe
   * @return {@code {"erreur": "...", "code": "reinitialisation_requise"}}
   */
  @ExceptionHandler(CredentialsExpiredException.class)
  @ResponseStatus(HttpStatus.FORBIDDEN)
  public Map<String, Object> gererMotDePasseExige(final CredentialsExpiredException ex) {
    return Map.of(
        CLE_ERREUR,
        "Un nouveau mot de passe est exigé : utilisez « Mot de passe oublié ».",
        "code",
        "reinitialisation_requise");
  }

  /**
   * Retourne 401 pour les exceptions d'authentification Spring Security.
   *
   * @param ex l'exception d'authentification
   * @return {@code {"erreur": "Authentification requise."}}
   */
  @ExceptionHandler(AuthenticationException.class)
  @ResponseStatus(HttpStatus.UNAUTHORIZED)
  public Map<String, Object> gererErreurAuthentification(final AuthenticationException ex) {
    return Map.of(CLE_ERREUR, "Authentification requise.");
  }

  /**
   * Retourne 500 en cas d'erreur d'accès aux données (hors doublon).
   *
   * @param ex l'exception JDBC/Spring Data
   * @param request la requête HTTP entrante
   * @return {@code {"erreur": "Erreur de base de données."}}
   */
  @ExceptionHandler(DataAccessException.class)
  @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
  public Map<String, Object> gererErreurBd(
      final DataAccessException ex, final HttpServletRequest request) {
    LOG.error("Erreur d'accès aux données", ex);
    logErreurServeur(request, ex);
    return Map.of(CLE_ERREUR, "Erreur de base de données.");
  }

  /**
   * Retourne 500 pour toute exception non traitée par les handlers précédents.
   *
   * @param ex l'exception inattendue
   * @param request la requête HTTP entrante
   * @return {@code {"erreur": "Une erreur inattendue s'est produite."}}
   */
  @ExceptionHandler(Exception.class)
  @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
  public Map<String, Object> gererErreurInattendue(
      final Exception ex, final HttpServletRequest request) {
    LOG.error("Erreur inattendue", ex);
    logErreurServeur(request, ex);
    return Map.of(CLE_ERREUR, "Une erreur inattendue s'est produite.");
  }

  // Frontière : l'échec est journalisé et l'appelant reçoit un repli.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void logErreurServeur(final HttpServletRequest request, final Exception ex) {
    try {
      final Map<String, Object> meta = new HashMap<>();
      meta.put("chemin", request.getServletPath());
      meta.put("methode", request.getMethod());
      meta.put("exception", ex.getClass().getSimpleName());
      logAdminService.logAdmin(
          "error", "web", "Erreur serveur : " + request.getServletPath(), meta);
    } catch (Exception e) {
      LOG.warn("échec de la journalisation admin d'une erreur serveur", e);
    }
  }
}
