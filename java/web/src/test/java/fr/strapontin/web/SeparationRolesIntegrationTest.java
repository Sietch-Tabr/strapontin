/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * {@code scripts/separer-roles.sh} sur un PostgreSQL réel, installé comme avant la séparation.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class SeparationRolesIntegrationTest {

  private static final String SU =
      "#!/bin/sh\nshift 3\nexport PGUSER=test PGPASSWORD=test\nexec sh -c \"$1\"\n";

  @Test
  void separation_baseExistante_rendLeRoleApplicatifIncapableDeModifierLeSchema() throws Exception {
    try (var postgres = new PostgreSQLContainer("postgres:19").withDatabaseName("strapontin")) {
      postgres.start();
      executer(
          postgres,
          "CREATE ROLE strapontin LOGIN PASSWORD 'ancien'",
          "ALTER DATABASE strapontin OWNER TO strapontin");
      migrer(postgres, "strapontin", "ancien");
      installer(postgres);

      lancer(postgres);
      lancer(postgres);

      final String env = lire(postgres, "cat /tmp/env");
      assertTrue(env.contains("SPRING_FLYWAY_USER=strapontin_migration"), env);
      final String secret =
          env.lines()
              .filter(l -> l.startsWith("SPRING_FLYWAY_PASSWORD="))
              .findFirst()
              .orElseThrow()
              .split("=", 2)[1];
      try (Connection application = connecter(postgres, "strapontin", "ancien");
          Statement requete = application.createStatement()) {
        requete.execute("INSERT INTO artistes (nom, nom_norm) VALUES ('A', 'a')");
        requete.executeQuery("SELECT count(*) FROM flyway_schema_history").close();
        assertThrows(SQLException.class, () -> requete.execute("CREATE TABLE intrus (x int)"));
        assertThrows(SQLException.class, () -> requete.execute("DROP TABLE artistes"));
      }
      try (Connection migration = connecter(postgres, "strapontin_migration", secret);
          Statement requete = migration.createStatement()) {
        requete.execute("ALTER TABLE artistes ADD COLUMN essai int");
        requete.execute("CREATE TABLE suivante (id serial PRIMARY KEY)");
      }
      migrer(postgres, "strapontin_migration", secret);
      try (Connection application = connecter(postgres, "strapontin", "ancien");
          Statement requete = application.createStatement()) {
        requete.execute("INSERT INTO suivante DEFAULT VALUES");
      }
    }
  }

  private static void installer(final PostgreSQLContainer postgres)
      throws IOException, InterruptedException {
    for (final String script : new String[] {"separer-roles.sh", "chemins.sh"}) {
      postgres.copyFileToContainer(
          MountableFile.forHostPath("../../scripts/" + script, 0755), "/tmp/scripts/" + script);
    }
    postgres.copyFileToContainer(
        org.testcontainers.images.builder.Transferable.of(
            SU.getBytes(StandardCharsets.UTF_8), 0755),
        "/tmp/bin/su");
    lire(postgres, "printf 'SPRING_DATASOURCE_USERNAME=strapontin\\n' > /tmp/env");
  }

  private static void lancer(final PostgreSQLContainer postgres)
      throws IOException, InterruptedException {
    lire(postgres, "PATH=/tmp/bin:$PATH ENV_FICHIER=/tmp/env bash /tmp/scripts/separer-roles.sh");
  }

  private static String lire(final PostgreSQLContainer postgres, final String commande)
      throws IOException, InterruptedException {
    final ExecResult resultat = postgres.execInContainer("bash", "-c", commande);
    assertEquals(0, resultat.getExitCode(), resultat.getStdout() + resultat.getStderr());
    return resultat.getStdout();
  }

  private static void executer(final PostgreSQLContainer postgres, final String... ordres)
      throws SQLException {
    try (Connection admin = connecter(postgres, postgres.getUsername(), postgres.getPassword());
        Statement requete = admin.createStatement()) {
      for (final String ordre : ordres) {
        requete.execute(ordre);
      }
    }
  }

  private static Connection connecter(
      final PostgreSQLContainer postgres, final String utilisateur, final String secret)
      throws SQLException {
    return DriverManager.getConnection(postgres.getJdbcUrl(), utilisateur, secret);
  }

  private static void migrer(
      final PostgreSQLContainer postgres, final String utilisateur, final String secret) {
    Flyway.configure()
        .dataSource(postgres.getJdbcUrl(), utilisateur, secret)
        .ignoreMigrationPatterns("*:missing")
        .load()
        .migrate();
  }
}
