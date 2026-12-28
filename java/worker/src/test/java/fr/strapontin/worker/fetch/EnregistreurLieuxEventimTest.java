/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.fetch;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fr.strapontin.sources.eventim.EventimSource;
import fr.strapontin.sources.eventim.LieuEventim;
import fr.strapontin.worker.LogsAdminWorker;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class EnregistreurLieuxEventimTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final EventimSource eventim = mock(EventimSource.class);
  private final LogsAdminWorker logsAdmin = mock(LogsAdminWorker.class);
  private final EnregistreurLieuxEventim enregistreur =
      new EnregistreurLieuxEventim(jdbc, eventim, logsAdmin);

  @BeforeEach
  void lieuxEnregistres() {
    when(jdbc.queryForList(anyString(), anyMap(), eq(String.class)))
        .thenReturn(List.of("internal:connu@75005"));
  }

  @Test
  void signalerLieuxAbsents_lieuNonEnregistreOuIllisible_avertit() {
    when(eventim.preleverLieuxDecouverts())
        .thenReturn(
            List.of(
                new LieuEventim("internal:connu@75005", "Connu", null, null, null),
                new LieuEventim("internal:perdu@75009", "Perdu", null, null, null),
                new LieuEventim(null, "Illisible", null, null, null)));

    enregistreur.signalerLieuxAbsents();

    verify(logsAdmin)
        .inserer(
            eq("warn"),
            eq("lieux-eventim"),
            anyString(),
            eq(Map.of("lieux", List.of("Illisible", "Perdu"))));
  }

  @Test
  void signalerLieuxAbsents_tousEnregistres_nEcritRien() {
    when(eventim.preleverLieuxDecouverts())
        .thenReturn(List.of(new LieuEventim("internal:connu@75005", "Connu", null, null, null)));

    enregistreur.signalerLieuxAbsents();

    verifyNoInteractions(logsAdmin);
  }
}
