/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import fr.strapontin.web.ApresCommit;
import fr.strapontin.web.WorkerTriggerUtils;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.artiste.ArtisteService;
import fr.strapontin.web.salle.SalleService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Service d'import/export des préférences utilisateur.
 *
 * <p>L'import est atomique — un échec partiel annule tout.
 *
 * @since 2.1.0
 * @author Kwaite
 */
@Service
public class PreferencesService {

  private static final Logger LOG = LoggerFactory.getLogger(PreferencesService.class);
  private static final String CLE_USER_ID = "userId";
  private static final String WORKER_URL = "http://localhost:8081/trigger";
  private static final Pattern VENUE_ID_PATTERN = Pattern.compile("[a-zA-Z0-9\\-]{1,64}");

  private final NamedParameterJdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final RestClient restClient;
  private final LogAdminService logAdminService;
  private final PreferencesImportSuivis suivis;
  private final SalleService salleService;
  private final PreferencesExportService preferencesExportService;

  /**
   * @param jdbc accès JDBC
   * @param objectMapper désérialiseur JSON
   * @param restClient client HTTP partagé (module web), pour déclencher le worker
   * @param logAdminService journalisation des actions admin
   * @param artisteService résolution d'UUID artiste avec dédup floue
   * @param salleService résolution d'UUID salle avec dédup floue
   */
  public PreferencesService(
      final NamedParameterJdbcTemplate jdbc,
      final ObjectMapper objectMapper,
      final RestClient restClient,
      final LogAdminService logAdminService,
      final ArtisteService artisteService,
      final SalleService salleService) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.restClient = restClient;
    this.logAdminService = logAdminService;
    this.suivis = new PreferencesImportSuivis(jdbc, artisteService, salleService);
    this.salleService = salleService;
    this.preferencesExportService = new PreferencesExportService(jdbc);
  }

  /**
   * Désérialise et valide un fichier d'export.
   *
   * @param contenu octets du fichier JSON
   * @return l'export désérialisé, ou {@code null} si invalide
   */
  // Frontière : l'échec est journalisé et l'appelant reçoit un repli.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public ExportComplet deserialiserExport(final byte[] contenu) {
    try {
      return objectMapper.readValue(contenu, ExportComplet.class);
    } catch (JacksonException e) {
      // Fichier fourni par l'utilisateur : une erreur de format n'est pas une panne.
      LOG.info("Import préférences : fichier illisible ({})", e.getClass().getSimpleName());
      return null;
    } catch (Exception e) {
      LOG.warn("Import préférences : désérialisation échouée", e);
      return null;
    }
  }

  /**
   * Importe les préférences dans une transaction atomique.
   * @param userId identifiant de l'utilisateur
   * @param export export désérialisé
   * @param ecraser {@code true} pour remplacer artistes/salles existants
   * @param importerConfig {@code true} pour remplacer toute la config
   * @return résultat de l'import (traités/rejetés)
   */
  @Transactional
  public ResultatImportComplet importer(
      final String userId,
      final ExportComplet export,
      final boolean ecraser,
      final boolean importerConfig) {
    Objects.requireNonNull(export, "export");
    PreferencesImportSuivis.verifierVolume(export.artistes(), export.salles());
    if (export.config() != null) {
      UserConfigService.verifierConfigImportee(export.config());
    }
    final SuppressionEcraser suppression = supprimerExistantSiEcraser(userId, ecraser, export);

    int[] artistes = {0, 0};
    int[] salles = {0, 0};

    if (export.artistes() != null) {
      artistes = suivis.importerArtistes(userId, export.artistes());
    }
    final List<UUID> sallesAjoutees = new ArrayList<>();
    if (export.salles() != null) {
      salles = suivis.importerSalles(userId, export.salles(), sallesAjoutees);
    }

    if (importerConfig && export.config() != null) {
      importerConfig(userId, export.config());
    } else if (!ecraser && export.config() != null && export.config().departements() != null) {
      fusionnerDepartements(userId, export.config().departements().toArray(String[]::new));
    }

    declencherWorkerApresImport(sallesAjoutees);
    final ResultatImportComplet resultat =
        new ResultatImportComplet(artistes[0], salles[0], artistes[1] + salles[1]);
    journaliserImport(userId, resultat, ecraser, suppression);
    return resultat;
  }

  private record SuppressionEcraser(int nbArtistes, int nbSalles) {}

  // Une rubrique absente du fichier n'est pas une rubrique à vider.
  private SuppressionEcraser supprimerExistantSiEcraser(
      final String userId, final boolean ecraser, final ExportComplet export) {
    if (!ecraser) {
      return new SuppressionEcraser(0, 0);
    }
    final int nbSupprimesArtistes =
        export.artistes() == null
            ? 0
            : jdbc.update(
                "DELETE FROM user_artistes WHERE user_id = :userId", Map.of(CLE_USER_ID, userId));
    final int nbSupprimesSalles =
        export.salles() == null
            ? 0
            : jdbc.update(
                "DELETE FROM user_salles WHERE user_id = :userId", Map.of(CLE_USER_ID, userId));
    LOG.warn(
        "import préférences mode écraser : {} artiste(s) et {} salle(s) supprimés userId={}",
        nbSupprimesArtistes,
        nbSupprimesSalles,
        userId);
    return new SuppressionEcraser(nbSupprimesArtistes, nbSupprimesSalles);
  }

  private void journaliserImport(
      final String userId,
      final ResultatImportComplet resultat,
      final boolean ecraser,
      final SuppressionEcraser suppression) {
    LOG.info(
        "import préférences userId={} artistes={} salles={} rejetes={} mode={}",
        userId,
        resultat.artistes(),
        resultat.salles(),
        resultat.rejetes(),
        ecraser ? "ecraser" : "fusionner");
    final String niveauLog = ecraser ? "warn" : "info";
    final Map<String, Object> metaImport = new LinkedHashMap<>();
    metaImport.put("userId", userId);
    metaImport.put("artistes", resultat.artistes());
    metaImport.put("salles", resultat.salles());
    metaImport.put("rejetes", resultat.rejetes());
    metaImport.put("mode", ecraser ? "ecraser" : "fusionner");
    if (ecraser) {
      metaImport.put("supprimesArtistes", suppression.nbArtistes());
      metaImport.put("supprimesSalles", suppression.nbSalles());
    }
    logAdminService.logAdmin(niveauLog, "web", "import préférences", metaImport);
  }

  /**
   * Exporte les préférences de l'utilisateur (artistes, salles, config).
   *
   * @param userId identifiant de l'utilisateur
   * @return l'export complet
   */
  public ExportComplet exporter(final String userId) {
    return preferencesExportService.exporter(userId);
  }

  private void importerConfig(final String userId, final ConfigExport config) {
    final String frequence =
        config.frequenceNotifications() != null ? config.frequenceNotifications() : "jamais";
    final boolean pushPermis = UserConfigService.pushPermis(frequence);
    final String[] depts =
        config.departements() != null
            ? config.departements().toArray(String[]::new)
            : new String[0];
    jdbc.update(
        """
        INSERT INTO user_config
            (user_id, departements, filtre_disponibles, frequence_notifications,
             notif_artistes, notif_salles, notif_artistes_push, notif_salles_push,
             theme, updated_at)
        VALUES (:userId, :depts, :filtreDisponibles, CAST(:frequence AS frequence_notif),
                :notifArtistes, :notifSalles,
                :notifArtistesPush AND EXISTS (
                  SELECT 1 FROM push_abonnements WHERE user_id = :userId),
                :notifSallesPush AND EXISTS (
                  SELECT 1 FROM push_abonnements WHERE user_id = :userId),
                CAST(:theme AS theme_interface), now())
        ON CONFLICT (user_id) DO UPDATE SET
            departements            = EXCLUDED.departements,
            filtre_disponibles      = EXCLUDED.filtre_disponibles,
            frequence_notifications = EXCLUDED.frequence_notifications,
            notif_artistes          = EXCLUDED.notif_artistes,
            notif_salles            = EXCLUDED.notif_salles,
            notif_artistes_push     = EXCLUDED.notif_artistes_push,
            notif_salles_push       = EXCLUDED.notif_salles_push,
            theme                   = EXCLUDED.theme,
            notif_nouvelle_version  = user_config.notif_nouvelle_version AND :pushPermis,
            updated_at              = now()
        """,
        Map.ofEntries(
            Map.entry(CLE_USER_ID, userId),
            Map.entry("depts", depts),
            Map.entry("filtreDisponibles", config.filtreDisponibles()),
            Map.entry("frequence", frequence),
            Map.entry("notifArtistes", pushPermis && config.notifArtistes()),
            Map.entry("notifSalles", pushPermis && config.notifSalles()),
            Map.entry("notifArtistesPush", pushPermis && config.notifArtistesPush()),
            Map.entry("notifSallesPush", pushPermis && config.notifSallesPush()),
            Map.entry("theme", config.theme() != null ? config.theme() : "auto"),
            Map.entry("pushPermis", pushPermis)));
  }

  private void fusionnerDepartements(final String userId, final String... nouveauxDepts) {
    jdbc.update(
        """
        UPDATE user_config
        SET departements = (
            SELECT ARRAY(
                SELECT DISTINCT unnest(departements || CAST(:depts AS text[]))
                ORDER BY 1
            )
        ),
        updated_at = now()
        WHERE user_id = :userId
        """,
        Map.of(CLE_USER_ID, userId, "depts", nouveauxDepts));
  }

  /**
   * Diffère le déclenchement du worker jusqu'après le commit de la transaction
   * d'import : sinon il serait sollicité avant que l'import soit visible.
   * @param sallesAjoutees salles nouvellement suivies, interrogées par leurs seules
   *     sources déjà connues en base
   */
  private void declencherWorkerApresImport(final List<UUID> sallesAjoutees) {
    final Runnable action =
        () -> {
          envoyerPostWorker(WORKER_URL + "/artiste");
          sallesAjoutees.forEach(salleService::declencherWorkerParSources);
        };
    ApresCommit.executer(action);
  }

  private void envoyerPostWorker(final String gabaritUrl, final Object... variables) {
    WorkerTriggerUtils.declencherWorkerAsync(
        restClient, LOG, gabaritUrl, "Déclenchement worker impossible : " + gabaritUrl, variables);
  }

  /** Résultat d'un import de préférences. */
  public record ResultatImportComplet(int artistes, int salles, int rejetes) {}

  /**
   * Nom du fichier d'export pour le téléchargement.
   *
   * @return nom avec la date du jour
   */
  public static String nomFichierExport() {
    return "strapontin-preferences-" + LocalDate.now() + ".json";
  }
}
