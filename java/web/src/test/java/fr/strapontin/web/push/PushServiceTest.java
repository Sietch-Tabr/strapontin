/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.push;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.config.ConfigService;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Tests unitaires pour {@link PushService}.
 *
 * @since 2.6.4
 * @author Kwaite
 */
class PushServiceTest {

  private NamedParameterJdbcTemplate jdbc;
  private LogAdminService logAdminService;
  private PushService service;

  @BeforeEach
  void setUp() {
    jdbc = mock(NamedParameterJdbcTemplate.class);
    logAdminService = mock(LogAdminService.class);
    service = new PushService(mock(ConfigService.class), jdbc, logAdminService);
    service.setSelf(service);
  }

  private static RequeteAbonnement abonnementValide() {
    return new RequeteAbonnement(
        "https://fcm.googleapis.com/fcm/send/test", new ClesAbonnement("p256dh", "auth"));
  }

  @Test
  void abonner_endpointManquant_leveErreurMetier() {
    assertThrows(
        ErreurMetier.class,
        () -> service.abonner("u1", new RequeteAbonnement(null, new ClesAbonnement("a", "b"))));
  }

  @Test
  void abonner_endpointVersApiInterneDuWorker_leveErreurMetierSansInserer() {
    final RequeteAbonnement requete =
        new RequeteAbonnement(
            "http://127.0.0.1:8081/trigger/job?typeJob=purger:concerts",
            new ClesAbonnement("p256dh", "auth"));

    assertThrows(ErreurMetier.class, () -> service.abonner("u1", requete));

    verify(jdbc, never()).update(anyString(), anyMap());
  }

  @Test
  void abonner_capNonAtteint_insereEtLogue() {
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(9);

    service.abonner("u1", abonnementValide());

    verify(jdbc)
        .update(
            org.mockito.ArgumentMatchers.contains("INSERT INTO push_abonnements"),
            org.mockito.ArgumentMatchers.any(
                org.springframework.jdbc.core.namedparam.SqlParameterSource.class));
    verify(logAdminService).logAdmin(eq("info"), eq("push"), anyString(), anyMap());
  }

  /**
   * le cap de 10 abonnements doit être respecté même si le COUNT et l'INSERT sont deux
   * requêtes distinctes — la vérification passe par une transaction SERIALIZABLE dédiée
   * (abonnerTransactionnel), pas testable directement ici (pas de vrai gestionnaire de
   * transactions en test unitaire), mais le comportement observable (rejet au cap) est vérifié.
   */
  @Test
  void abonner_capAtteint_leveErreurMetier429SansInserer() {
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(10);

    final ErreurMetier erreur =
        assertThrows(ErreurMetier.class, () -> service.abonner("u1", abonnementValide()));

    assertEquals(429, erreur.getStatus());
    verify(jdbc, never())
        .update(org.mockito.ArgumentMatchers.contains("INSERT INTO push_abonnements"), anyMap());
  }

  @Test
  @SuppressWarnings("unchecked")
  void listerAbonnements_utilisateurFourni_delegueAuJdbc() {
    final Instant creeLe = Instant.now();
    final OffsetDateTime horodatage = creeLe.atOffset(ZoneOffset.UTC);
    when(jdbc.query(anyString(), anyMap(), org.mockito.ArgumentMatchers.any(RowMapper.class)))
        .thenAnswer(
            invocation -> {
              final RowMapper<PushService.AbonnementDto> mapper = invocation.getArgument(2);
              final ResultSet rs = mock(ResultSet.class);
              when(rs.getString("endpoint")).thenReturn("https://push.exemple/abc");
              when(rs.getObject("cree_le", OffsetDateTime.class)).thenReturn(horodatage);
              return List.of(mapper.mapRow(rs, 0));
            });

    final var resultat = service.listerAbonnements("u1");

    assertEquals(1, resultat.size());
    assertEquals("https://push.exemple/abc", resultat.get(0).endpoint());
  }
}
