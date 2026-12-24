/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.admin.LogAdminService;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;

/**
 * Tests unitaires pour {@link AuthEvenementListener}.
 *
 * @since 3.0.0
 * @author Kwaite
 */
class AuthEvenementListenerTest {

  private LogAdminService logAdminService;
  private AlerteActiviteUtilisateurService alerteActiviteUtilisateurService;
  private NamedParameterJdbcTemplate jdbc;
  private AuthEvenementListener listener;

  @BeforeEach
  void setUp() {
    logAdminService = mock(LogAdminService.class);
    alerteActiviteUtilisateurService = mock(AlerteActiviteUtilisateurService.class);
    jdbc = mock(NamedParameterJdbcTemplate.class);
    listener = new AuthEvenementListener(logAdminService, alerteActiviteUtilisateurService, jdbc);
  }

  private AbstractAuthenticationFailureEvent evenementEchec(final String identifiant) {
    final UsernamePasswordAuthenticationToken auth =
        UsernamePasswordAuthenticationToken.unauthenticated(identifiant, "x");
    return new AuthenticationFailureBadCredentialsEvent(
        auth, new BadCredentialsException("mauvais mot de passe"));
  }

  @Test
  void surSuccesAuthentification_connexionReussie_consigneEnInfo() {
    final UtilisateurDetails details =
        new UtilisateurDetails("u1", "alice", "alice@test.fr", "", "user", false, false, false);
    final AuthenticationSuccessEvent event =
        new AuthenticationSuccessEvent(
            UsernamePasswordAuthenticationToken.authenticated(details, null, null));

    listener.surSuccesAuthentification(event);

    verify(logAdminService).logAdmin(eq("info"), eq("auth"), anyString(), anyMap());
    verify(jdbc)
        .update(
            org.mockito.ArgumentMatchers.contains("derniere_connexion_le = now()"),
            eq(java.util.Map.of("id", "u1")));
  }

  @Test
  void surEchecAuthentification_sousLeSeuil_neDeclenchePasDAlerte() {
    when(logAdminService.compterEchecsConnexionRecents(eq("alice"), anyLong())).thenReturn(3L);

    listener.surEchecAuthentification(evenementEchec("alice"));

    verify(logAdminService).logAdmin(eq("warn"), eq("auth"), anyString(), anyMap());
    verify(alerteActiviteUtilisateurService, never())
        .notifierEchecsConnexionRepetes(anyString(), anyInt(), anyInt());
  }

  @Test
  void surEchecAuthentification_atteintLeSeuil_declencheLAlerteUneSeuleFois() {
    when(alerteActiviteUtilisateurService.compteExiste("alice")).thenReturn(true);
    when(logAdminService.compterEchecsConnexionRecents(eq("alice"), anyLong())).thenReturn(5L);

    listener.surEchecAuthentification(evenementEchec("alice"));

    verify(alerteActiviteUtilisateurService).notifierEchecsConnexionRepetes("alice", 5, 15);
  }

  @Test
  void surEchecAuthentification_depasseLeSeuil_neReDeclenchePasLAlerte() {
    when(logAdminService.compterEchecsConnexionRecents(eq("alice"), anyLong())).thenReturn(6L);

    listener.surEchecAuthentification(evenementEchec("alice"));

    verify(alerteActiviteUtilisateurService, never())
        .notifierEchecsConnexionRepetes(anyString(), anyInt(), anyInt());
  }

  @Test
  void identifiantJournal_formeDIdentifiant_resteLisible() {
    assertEquals("alice.dupont-2", AuthEvenementListener.identifiantJournal("alice.dupont-2"));
  }

  @Test
  void identifiantJournal_motDePasseSaisiParErreur_neSeRetrouvePasEnClair() {
    final String saisie = "Mon mot de passe secret !\nINFO faux";

    final String journal = AuthEvenementListener.identifiantJournal(saisie);

    assertTrue(journal.startsWith("saisie invalide "));
    assertFalse(journal.contains("secret"));
    assertFalse(journal.contains("\n"));
  }

  @Test
  void surEchecAuthentification_casseVariee_compteSousLeMemeIdentifiant() {
    when(alerteActiviteUtilisateurService.compteExiste("alice")).thenReturn(true);

    listener.surEchecAuthentification(evenementEchec("ALICE"));

    verify(logAdminService).compterEchecsConnexionRecents(eq("alice"), anyLong());
  }

  @Test
  void surEchecAuthentification_saisieSansCompte_neLaConsignePas() {
    listener.surEchecAuthentification(evenementEchec("MotDePasse2026"));

    final ArgumentCaptor<Map<String, Object>> meta = ArgumentCaptor.forClass(Map.class);
    verify(logAdminService).logAdmin(eq("warn"), eq("auth"), anyString(), meta.capture());
    assertFalse(meta.getValue().toString().toLowerCase(Locale.ROOT).contains("motdepasse2026"));
  }
}
