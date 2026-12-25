package fr.strapontin.web.salle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConfirmationLieuTest {

  private final SalleRepository salleRepository = mock(SalleRepository.class);
  private final ConfirmationLieu confirmation = new ConfirmationLieu(salleRepository);

  @Test
  void lieuTicketmaster_jamaisPropose_estEcarte() {
    assertNull(confirmation.lieuTicketmaster("tm-1"));
    assertNull(confirmation.lieuOsm("node/1"));
    assertNull(confirmation.lieuWikidata("Q1"));
  }

  @Test
  void retenir_suggestionsEnvoyees_confirmeLeursIdentifiants() {
    confirmation.retenir(
        List.of(new ResultatSalle("Olympia", "Paris", "tm-1", "osm", "node/1", "Q1", "75")));

    assertEquals("tm-1", confirmation.lieuTicketmaster("tm-1"));
    assertEquals("node/1", confirmation.lieuOsm("node/1"));
    assertEquals("Q1", confirmation.lieuWikidata("Q1"));
  }

  @Test
  void lieuTicketmaster_dejaPorteParUneSalle_estRetenu() {
    when(salleRepository.trouverParIdentifiants("tm-2", null)).thenReturn(UUID.randomUUID());

    assertEquals("tm-2", confirmation.lieuTicketmaster("tm-2"));
  }
}
