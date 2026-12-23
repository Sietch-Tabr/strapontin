package fr.strapontin.web.email;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import fr.strapontin.web.admin.LogAdminService;
import org.junit.jupiter.api.Test;

/**
 * Jeton du statut de sauvegarde : un appel non autorisé ne journalise ni n'alerte.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class BackupAlerteControllerTest {

  private final EmailAlerteService alertes = mock(EmailAlerteService.class);
  private final LogAdminService journal = mock(LogAdminService.class);
  private final BackupAlerteController controller =
      new BackupAlerteController(alertes, journal, "secret");

  @Test
  void signalerStatut_jetonFaux_refuseSansRienFaire() {
    final var reponse = controller.signalerStatut("echec", "h", "r", "a", "Bearer faux");

    assertEquals(403, reponse.getStatusCode().value());
    verifyNoInteractions(alertes, journal);
  }

  @Test
  void signalerStatut_echecAutorise_alerte() {
    controller.signalerStatut("echec", "h", "disque plein", "a", "Bearer secret");

    verify(alertes).envoyerAlerteBackup("h", "disque plein");
  }
}
