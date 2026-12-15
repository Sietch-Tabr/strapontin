/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import fr.strapontin.web.admin.LogAdminService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Tests unitaires de {@link GlobalExceptionHandler}.
 *
 * <p>Vérifie que chaque handler retourne le code HTTP et le message attendus.
 *
 * @since 2.1.2
 * @author Kwaite
 */
@ExtendWith(MockitoExtension.class)
class GlobalExceptionHandlerTest {

  @Mock private LogAdminService logAdminService;
  @Mock private HttpServletRequest request;

  private GlobalExceptionHandler handler;

  @BeforeEach
  void setUp() {
    handler = new GlobalExceptionHandler(logAdminService);
  }

  @Test
  void gererDoublon_duplicateKeyException_retourne409AvecMessageGenerique() {
    final Map<String, Object> rep = handler.gererDoublon(new DuplicateKeyException("pk violation"));
    assertEquals("Cette ressource existe déjà.", rep.get("erreur"));
  }

  @Test
  void gererRessourceDejaExistante_exceptionLevee_retourne409AvecMessageException() {
    final var ex = new RessourceDejaExistante("Cet artiste est déjà dans votre liste.");
    final Map<String, Object> rep = handler.gererRessourceDejaExistante(ex);
    assertEquals("Cet artiste est déjà dans votre liste.", rep.get("erreur"));
  }

  @Test
  void gererClientDeconnecte_connexionInterrompue_neJournalisePasEnErreur() {
    handler.gererClientDeconnecte(new ClientAbortException("Relais brisé (pipe)"));

    verifyNoInteractions(logAdminService);
  }

  // Client parti pendant la réponse d'une requête asynchrone : l'exception de Spring qui enveloppe
  // l'erreur d'entrée-sortie n'est pas une erreur du serveur.
  @Test
  void gererClientDeconnecte_reponseAsynchroneInutilisable_neJournalisePasEnErreur() {
    handler.gererClientDeconnecte(
        new AsyncRequestNotUsableException("ServletResponse failed to flushBuffer: Relais brisé"));

    verifyNoInteractions(logAdminService);
  }

  @Test
  void gererCorpsIllisible_booleenAbsent_retourneMessageGeneriqueSansJournaliser() {
    final HttpMessageNotReadableException ex =
        new HttpMessageNotReadableException(
            "Cannot map `null` into type `boolean`", new MockHttpInputMessage(new byte[0]));

    final Map<String, Object> rep = handler.gererCorpsIllisible(ex);

    assertEquals("Requête invalide.", rep.get("erreur"));
    verifyNoInteractions(logAdminService);
  }

  @Test
  void gererValidation_champsInvalide_retourne400AvecPremierMessage() {
    final BindingResult bindingResult = mock(BindingResult.class);
    when(bindingResult.getFieldErrors())
        .thenReturn(List.of(new FieldError("obj", "nom", "Le nom est obligatoire.")));
    final MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
    when(ex.getBindingResult()).thenReturn(bindingResult);

    final Map<String, Object> rep = handler.gererValidation(ex);

    assertEquals("Le nom est obligatoire.", rep.get("erreur"));
  }

  @Test
  void gererValidation_sansChampErreur_retourne400AvecMessageGenerique() {
    final BindingResult bindingResult = mock(BindingResult.class);
    when(bindingResult.getFieldErrors()).thenReturn(List.of());
    final MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
    when(ex.getBindingResult()).thenReturn(bindingResult);

    final Map<String, Object> rep = handler.gererValidation(ex);

    assertEquals("Données invalides.", rep.get("erreur"));
  }

  @Test
  void gererRessourceIntrouvable_exceptionLevee_retourne404() {
    final Map<String, Object> rep =
        handler.gererRessourceIntrouvable(mock(NoResourceFoundException.class));
    assertEquals("Ressource introuvable.", rep.get("erreur"));
  }

  @Test
  void gererMethodeNonSupportee_exceptionLevee_retourne405() {
    final Map<String, Object> rep =
        handler.gererMethodeNonSupportee(new HttpRequestMethodNotSupportedException("DELETE"));
    assertEquals("Méthode non supportée.", rep.get("erreur"));
  }

  @Test
  void gererErreurBd_dataAccessException_retourne500() {
    when(request.getServletPath()).thenReturn("/api/test");
    when(request.getMethod()).thenReturn("GET");
    final Map<String, Object> rep =
        handler.gererErreurBd(new DataRetrievalFailureException("connexion JDBC perdue"), request);
    assertEquals("Erreur de base de données.", rep.get("erreur"));
  }

  @Test
  void gererErreurAuthentification_exceptionLevee_retourne401() {
    final Map<String, Object> rep =
        handler.gererErreurAuthentification(new BadCredentialsException("identifiants invalides"));
    assertEquals("Authentification requise.", rep.get("erreur"));
  }

  @Test
  void gererErreurMetier_statutPersonnalise_retourneStatutDeLException() {
    final ResponseEntity<Map<String, Object>> rep =
        handler.gererErreurMetier(new ErreurMetier("Limite atteinte.", 422));
    assertEquals(422, rep.getStatusCode().value());
    assertEquals("Limite atteinte.", rep.getBody().get("erreur"));
  }

  @Test
  void gererErreurMetier_sansStatut_retourne400() {
    final ResponseEntity<Map<String, Object>> rep =
        handler.gererErreurMetier(new ErreurMetier("Données invalides."));
    assertEquals(400, rep.getStatusCode().value());
    assertEquals("Données invalides.", rep.getBody().get("erreur"));
  }

  @Test
  void gererErreurInattendue_logAdminEnEchec_retourneQuandMemeLaReponse() {
    when(request.getServletPath()).thenReturn("/api/test");
    when(request.getMethod()).thenReturn("GET");
    doThrow(new RuntimeException("base indisponible"))
        .when(logAdminService)
        .logAdmin(anyString(), anyString(), anyString(), any());

    final Map<String, Object> rep =
        handler.gererErreurInattendue(new RuntimeException("panne"), request);

    assertEquals("Une erreur inattendue s'est produite.", rep.get("erreur"));
  }
}
