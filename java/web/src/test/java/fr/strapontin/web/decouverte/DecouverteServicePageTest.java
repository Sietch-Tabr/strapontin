/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.decouverte;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.concert.FiltreConcerts;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.client.RestClient;

class DecouverteServicePageTest {

  @Test
  void decouvrir_pageHorsBornes_leve400SansInterrogerLaBase() {
    final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    final DecouverteService service = new DecouverteService(jdbc, mock(RestClient.class));
    final FiltreConcerts filtre =
        new FiltreConcerts(
            null, null, null, null, null, Integer.MAX_VALUE, null, null, null, null, null);

    final ErreurMetier erreur =
        assertThrows(ErreurMetier.class, () -> service.decouvrir("u1", filtre));

    assertEquals(400, erreur.getStatus());
    verifyNoInteractions(jdbc);
  }
}
