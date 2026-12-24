package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;

class ReportPrincipalTest {

  @SuppressWarnings("unchecked")
  private final FindByIndexNameSessionRepository<Session> sessions =
      mock(FindByIndexNameSessionRepository.class);

  @AfterEach
  void vider() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void reporter_adresseChangee_fermeLesAutresSessionsEtActualiseLaCourante() {
    final MockHttpSession courante = new MockHttpSession();
    final UtilisateurDetails actualise =
        new UtilisateurDetails("u1", "login", "nouvelle@test.fr", "", "user", false, false, false);
    when(sessions.findByPrincipalName(actualise.identifiant()))
        .thenReturn(Map.of(courante.getId(), mock(Session.class), "autre", mock(Session.class)));

    ReportPrincipal.reporter(sessions, actualise, courante);

    verify(sessions).deleteById("autre");
    verify(sessions, never()).deleteById(courante.getId());
    assertEquals(actualise, SecurityContextHolder.getContext().getAuthentication().getPrincipal());
  }

  @Test
  void reporter_sansSessionCourante_fermeToutSansPoserDeContexte() {
    final UtilisateurDetails actualise =
        new UtilisateurDetails("u1", "login", "a@test.fr", "", "user", false, false, false);
    when(sessions.findByPrincipalName(anyString()))
        .thenReturn(Map.of("autre", mock(Session.class)));

    ReportPrincipal.reporter(sessions, actualise, null);

    verify(sessions).deleteById("autre");
  }
}
