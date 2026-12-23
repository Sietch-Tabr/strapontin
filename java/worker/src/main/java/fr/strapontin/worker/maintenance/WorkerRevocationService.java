/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.maintenance;

import fr.strapontin.core.JournalAdmin;
import fr.strapontin.worker.persister.PersisterConcerts.ResultatPersistance;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Job de révocation des admins dont le préavis est écoulé — extrait de {@code
 * WorkerService}, délégué par la tâche planifiée {@code revoquerAdmins} ({@code
 * TachesPlanifiees}).
 * @since 2.0.0 (extrait dans sa forme actuelle en 2.7.0)
 * @author Kwaite
 */
@Service
public class WorkerRevocationService {

  private static final Logger LOG = LoggerFactory.getLogger(WorkerRevocationService.class);

  private static final String SQL_REVOQUER_ADMINS =
      """
      WITH retrogrades AS (
        UPDATE users SET role = 'user', revocation_admin_le = NULL
        WHERE revocation_admin_le < now() AND role = 'admin'
        RETURNING username
      ), sessions AS (
        DELETE FROM spring_session
        WHERE principal_name IN (SELECT username FROM retrogrades)
      )
      SELECT CAST(count(*) AS integer) FROM retrogrades
      """;

  private final NamedParameterJdbcTemplate jdbc;
  private final WorkerStatsService workerStatsService;
  private final JournalAdmin journal;

  /**
   * @param jdbc accès JDBC
   * @param workerStatsService journalisation du bilan de révocation
   */
  public WorkerRevocationService(
      final NamedParameterJdbcTemplate jdbc, final WorkerStatsService workerStatsService) {
    this.jdbc = jdbc;
    this.workerStatsService = workerStatsService;
    this.journal = new JournalAdmin(jdbc, JsonMapper.builder().build());
  }

  /**
   * Révoque les admins dont le délai de préavis est écoulé — détail
   * (rôle rétrogradé, sessions révoquées) : CLAUDE.md,
   * Sécurité admin/sessions.
   */
  public void executerRevoquerAdmins() {
    LOG.info("revoquer:admins démarré");
    workerStatsService.executerAvecStats(
        LOG,
        "revoquer:admins",
        () -> {
          // Une seule instruction : sans suppression des sessions, pas de rétrogradation.
          final int nb =
              Objects.requireNonNull(
                  jdbc.queryForObject(SQL_REVOQUER_ADMINS, Map.of(), Integer.class));
          LOG.info("revoquer:admins terminé nb={}", nb);
          if (nb > 0) {
            journal.ecrireDansLaTransaction(
                "warn",
                "admin",
                "révocation admin effective — " + nb + " compte(s) rétrogradé(s)",
                Map.of());
          }
          return new ResultatPersistance(0, nb);
        });
  }
}
