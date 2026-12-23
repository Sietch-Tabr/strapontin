/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.artiste.ArtisteService;
import fr.strapontin.web.salle.SalleService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Tests unitaires pour {@link PreferencesService} — focus sur la dédup floue de l'import.
 *
 * @since 2.6.4
 * @author Kwaite
 */
class PreferencesServiceTest {

  private NamedParameterJdbcTemplate jdbc;
  private LogAdminService logAdminService;
  private ArtisteService artisteService;
  private SalleService salleService;
  private PreferencesService service;

  @BeforeEach
  void setUp() {
    jdbc = mock(NamedParameterJdbcTemplate.class);
    logAdminService = mock(LogAdminService.class);
    artisteService = mock(ArtisteService.class);
    salleService = mock(SalleService.class);
    // Exception nommée (worker injoignable) plutôt qu'un post() non stubé qui
    // retourne null, indiscernable d'un vrai bug dans les logs.
    final RestClient restClient = mock(RestClient.class);
    when(restClient.post()).thenThrow(new RuntimeException("worker injoignable"));
    service =
        new PreferencesService(
            jdbc, new ObjectMapper(), restClient, logAdminService, artisteService, salleService);
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(0);
  }

  private ExportComplet exportAvecConfig(
      final String frequence, final String theme, final List<String> departements) {
    return new ExportComplet(
        1,
        "2026-12-06",
        null,
        null,
        new ConfigExport(departements, true, frequence, false, false, false, false, theme));
  }

  @Test
  void importer_frequenceInconnue_leve400SansEcrireEnBase() {
    final ExportComplet export = exportAvecConfig("toutes_les_minutes", "auto", List.of("75"));

    final ErreurMetier erreur =
        assertThrows(ErreurMetier.class, () -> service.importer("u1", export, true, true));

    assertEquals(400, erreur.getStatus());
    verify(jdbc, never()).update(anyString(), anyMap());
  }

  @Test
  void importer_themeInconnu_leve400() {
    final ExportComplet export = exportAvecConfig("jamais", "fluo", List.of("75"));

    assertThrows(ErreurMetier.class, () -> service.importer("u1", export, false, true));
  }

  @Test
  void importer_departementInvalide_leve400MemeSansImporterLaConfig() {
    final ExportComplet export = exportAvecConfig("jamais", "auto", List.of("75", "abc"));

    assertThrows(ErreurMetier.class, () -> service.importer("u1", export, false, false));
  }

  /**
   * importer un artiste dont le nom est un doublon flou d'un artiste déjà suivi
   * ("The Rolling Stones" vs "Rolling Stones" déjà présent) doit réutiliser le même UUID via
   * ArtisteService.resoudreArtisteId, plutôt qu'un ON CONFLICT exact sur nom_norm qui créerait un
   * second artiste distinct.
   */
  @Test
  void importerArtistes_doublonFlou_reutiliseUuidResoluParArtisteService() {
    final UUID artisteExistant = UUID.randomUUID();
    when(artisteService.resoudreArtisteId(eq("The Rolling Stones"), anyString()))
        .thenReturn(artisteExistant);
    when(jdbc.update(anyString(), anyMap())).thenReturn(1);

    final ExportComplet export =
        new ExportComplet(
            1, "2026-07-04", List.of(new ArtisteExport("The Rolling Stones", null)), null, null);

    final PreferencesService.ResultatImportComplet resultat =
        service.importer("u1", export, false, false);

    assertEquals(1, resultat.artistes());
    verify(artisteService).resoudreArtisteId(eq("The Rolling Stones"), anyString());
    verify(jdbc)
        .update(
            org.mockito.ArgumentMatchers.contains("INSERT INTO user_artistes"),
            org.mockito.ArgumentMatchers.argThat((Map<String, ?> params) ->
                artisteExistant.toString().equals(params.get("artisteId"))));
    // Aucun INSERT direct dans `artistes` — la résolution passe entièrement par ArtisteService.
    verify(jdbc, never())
        .update(org.mockito.ArgumentMatchers.contains("INSERT INTO artistes"), anyMap());
  }

  // même principe côté salles — SalleService.resoudreSalleId plutôt qu'un ON CONFLICT
  // exact sur salle_cle.
  @Test
  void importerSalles_doublonFlou_reutiliseUuidResoluParSalleService() {
    final UUID salleExistante = UUID.randomUUID();
    when(salleService.resoudreSalleId(eq("Zenith Paris"), anyString(), isNull()))
        .thenReturn(salleExistante);
    when(jdbc.update(anyString(), anyMap())).thenReturn(1);

    final ExportComplet export =
        new ExportComplet(
            1, "2026-07-04", null, List.of(new SalleExport(null, null, "Zenith Paris")), null);

    final PreferencesService.ResultatImportComplet resultat =
        service.importer("u1", export, false, false);

    assertEquals(1, resultat.salles());
    verify(salleService).resoudreSalleId(eq("Zenith Paris"), anyString(), isNull());
    verify(jdbc, never())
        .update(org.mockito.ArgumentMatchers.contains("INSERT INTO salles"), anyMap());
  }

  @Test
  void importerArtistes_capAtteintPartiellement_tronqueEtRejetteLeSurplus() {
    when(jdbc.queryForObject(
            org.mockito.ArgumentMatchers.contains("user_artistes"), anyMap(), eq(Integer.class)))
        .thenReturn(498);
    when(artisteService.resoudreArtisteId(anyString(), anyString())).thenReturn(UUID.randomUUID());
    when(jdbc.update(anyString(), anyMap())).thenReturn(1);

    final ExportComplet export =
        new ExportComplet(
            1,
            "2026-07-04",
            List.of(
                new ArtisteExport("Artiste 1", null),
                new ArtisteExport("Artiste 2", null),
                new ArtisteExport("Artiste 3", null)),
            null,
            null);

    final PreferencesService.ResultatImportComplet resultat =
        service.importer("u1", export, false, false);

    assertEquals(2, resultat.artistes(), "seuls 2 artistes doivent passer avant le cap de 500");
    assertEquals(1, resultat.rejetes());
  }

  @Test
  void importerSalles_capAtteintPartiellement_tronqueEtRejetteLeSurplus() {
    when(jdbc.queryForObject(
            org.mockito.ArgumentMatchers.contains("user_salles"), anyMap(), eq(Integer.class)))
        .thenReturn(199);
    when(salleService.resoudreSalleId(anyString(), anyString(), isNull()))
        .thenReturn(UUID.randomUUID());
    when(jdbc.update(anyString(), anyMap())).thenReturn(1);

    final ExportComplet export =
        new ExportComplet(
            1,
            "2026-07-04",
            null,
            List.of(new SalleExport(null, null, "Salle 1"), new SalleExport(null, null, "Salle 2")),
            null);

    final PreferencesService.ResultatImportComplet resultat =
        service.importer("u1", export, false, false);

    assertEquals(1, resultat.salles(), "seule 1 salle doit passer avant le cap de 200");
    assertEquals(1, resultat.rejetes());
  }

  @Test
  void importerSalles_nomEtSalleCleVides_estRejetee() {
    final ExportComplet export =
        new ExportComplet(1, "2026-07-04", null, List.of(new SalleExport(null, null, "   ")), null);

    final PreferencesService.ResultatImportComplet resultat =
        service.importer("u1", export, false, false);

    assertEquals(0, resultat.salles());
    assertEquals(1, resultat.rejetes());
    verify(salleService, never()).resoudreSalleId(anyString(), anyString(), isNull());
  }

  @Test
  void importer_modeEcraser_supprimeAvantReimport() {
    when(jdbc.update(org.mockito.ArgumentMatchers.contains("DELETE FROM user_artistes"), anyMap()))
        .thenReturn(3);
    when(jdbc.update(org.mockito.ArgumentMatchers.contains("DELETE FROM user_salles"), anyMap()))
        .thenReturn(2);

    final ExportComplet export = new ExportComplet(1, "2026-07-04", List.of(), List.of(), null);

    service.importer("u1", export, true, false);

    verify(jdbc)
        .update(org.mockito.ArgumentMatchers.contains("DELETE FROM user_artistes"), anyMap());
    verify(jdbc).update(org.mockito.ArgumentMatchers.contains("DELETE FROM user_salles"), anyMap());
  }

  @Test
  void importer_ecraserFaux_neSupprimeRien() {
    final ExportComplet export = new ExportComplet(1, "2026-07-04", null, null, null);

    service.importer("u1", export, false, false);

    verify(jdbc, never())
        .update(org.mockito.ArgumentMatchers.contains("DELETE FROM user_artistes"), anyMap());
    verify(jdbc, never())
        .update(org.mockito.ArgumentMatchers.contains("DELETE FROM user_salles"), anyMap());
  }

  @Test
  @SuppressWarnings("unchecked")
  void importer_fusionDepartements_sansEcraserNiImporterConfig() {
    final ConfigExport config =
        new ConfigExport(List.of("75", "92"), true, "jamais", false, false, false, false, "auto");
    final ExportComplet export = new ExportComplet(1, "2026-07-04", null, null, config);

    service.importer("u1", export, false, false);

    final ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
    verify(jdbc)
        .update(org.mockito.ArgumentMatchers.contains("SELECT DISTINCT unnest"), captor.capture());
    assertEquals("u1", captor.getValue().get("userId"));
    verify(jdbc, never())
        .update(org.mockito.ArgumentMatchers.contains("INSERT INTO user_config"), anyMap());
  }

  @Test
  @SuppressWarnings("unchecked")
  void importer_frequenceJamaisEtPushCoche_importePushAFaux() {
    final ConfigExport config =
        new ConfigExport(List.of("75"), true, "jamais", false, false, true, true, "auto");
    final ExportComplet export = new ExportComplet(1, "2026-07-04", null, null, config);

    service.importer("u1", export, false, true);

    final ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
    verify(jdbc)
        .update(org.mockito.ArgumentMatchers.contains("INSERT INTO user_config"), captor.capture());
    assertEquals(false, captor.getValue().get("notifArtistesPush"));
    assertEquals(false, captor.getValue().get("notifSallesPush"));
  }

  @Test
  void importer_importerConfigVrai_remplaceToute_neFusionnePas() {
    final ConfigExport config =
        new ConfigExport(List.of("75"), true, "quotidien", true, false, false, false, "sombre");
    final ExportComplet export = new ExportComplet(1, "2026-07-04", null, null, config);

    service.importer("u1", export, false, true);

    verify(jdbc).update(org.mockito.ArgumentMatchers.contains("INSERT INTO user_config"), anyMap());
    verify(jdbc, never())
        .update(org.mockito.ArgumentMatchers.contains("SELECT DISTINCT unnest"), anyMap());
  }

  @Test
  void exporterPuisImporter_roundTrip_conserveArtisteEtSalle() {
    when(jdbc.query(
            org.mockito.ArgumentMatchers.contains("user_artistes"),
            anyMap(),
            org.mockito.ArgumentMatchers.<RowMapper<ArtisteExport>>any()))
        .thenReturn(List.of(new ArtisteExport("Radiohead", "radiohead")));
    when(jdbc.query(
            org.mockito.ArgumentMatchers.contains("user_salles"),
            anyMap(),
            org.mockito.ArgumentMatchers.<RowMapper<SalleExport>>any()))
        .thenReturn(List.of(new SalleExport("zenithparis", null, "Zenith Paris")));
    when(jdbc.query(
            org.mockito.ArgumentMatchers.contains("user_config"),
            anyMap(),
            org.mockito.ArgumentMatchers.<RowMapper<ConfigExport>>any()))
        .thenReturn(List.of());

    final ExportComplet export = service.exporter("u1");

    when(artisteService.resoudreArtisteId(eq("Radiohead"), anyString()))
        .thenReturn(UUID.randomUUID());
    when(salleService.resoudreSalleId(eq("Zenith Paris"), anyString(), isNull()))
        .thenReturn(UUID.randomUUID());
    when(jdbc.update(anyString(), anyMap())).thenReturn(1);

    final PreferencesService.ResultatImportComplet resultat =
        service.importer("u2", export, false, false);

    assertEquals(1, resultat.artistes());
    assertEquals(1, resultat.salles());
    assertEquals(0, resultat.rejetes());
  }

  // Un fichier sans rubrique « artistes » ne demande pas de tout effacer.
  @Test
  void importer_modeEcraser_rubriquesAbsentes_neSupprimeRien() {
    service.importer("u1", new ExportComplet(1, "2026-07-04", null, null, null), true, false);

    verify(jdbc, never()).update(org.mockito.ArgumentMatchers.contains("DELETE FROM"), anyMap());
  }

  @Test
  void importer_entreesNullesOuTropLongues_sontRejetees() {
    final ExportComplet export =
        new ExportComplet(
            1,
            "2026-07-04",
            java.util.Arrays.asList(null, new ArtisteExport("a".repeat(201), null)),
            java.util.Arrays.asList(null, new SalleExport(null, "s".repeat(201), null)),
            null);

    final PreferencesService.ResultatImportComplet resultat =
        service.importer("u1", export, false, false);

    assertEquals(4, resultat.rejetes());
  }

  @Test
  void importer_artisteDejaSuivi_nEntamePasLaLimite() {
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(499);
    when(artisteService.resoudreArtisteId(anyString(), anyString())).thenReturn(UUID.randomUUID());
    when(jdbc.update(anyString(), anyMap())).thenReturn(0, 1);

    final PreferencesService.ResultatImportComplet resultat =
        service.importer(
            "u1",
            new ExportComplet(
                1,
                "2026-07-04",
                List.of(new ArtisteExport("Deja Suivi", null), new ArtisteExport("Neuf", null)),
                null,
                null),
            false,
            false);

    assertEquals(0, resultat.rejetes());
  }

  @Test
  void importer_frequenceAbsente_neCochePasLePush() {
    final ExportComplet export =
        new ExportComplet(
            1,
            "2026-07-04",
            null,
            null,
            new ConfigExport(List.of("75"), true, null, true, true, true, true, "auto"));
    @SuppressWarnings("unchecked")
    final org.mockito.ArgumentCaptor<java.util.Map<String, Object>> params =
        org.mockito.ArgumentCaptor.forClass(java.util.Map.class);

    service.importer("u1", export, false, true);

    verify(jdbc).update(org.mockito.ArgumentMatchers.contains("user_config"), params.capture());
    assertEquals(false, params.getValue().get("notifArtistesPush"));
    assertEquals(false, params.getValue().get("notifSallesPush"));
  }
}
