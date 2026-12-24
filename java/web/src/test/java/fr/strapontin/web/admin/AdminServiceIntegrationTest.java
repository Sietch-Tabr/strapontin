/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import fr.strapontin.web.AbstractWebIntegrationTest;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.email.EmailService;
import fr.strapontin.web.email.EmailServiceAdmin;
import fr.strapontin.web.email.EmailServiceSecurite;
import fr.strapontin.web.securite.VerificationRepository;
import java.sql.Timestamp;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Test d'intégration de {@link AdminService} avec PostgreSQL réel. Les tests
 * mockés ne reproduisent pas l'épuisement du pool HikariCP : celui-ci vérifie
 * que nom/email combiné à une rétrogradation est rejeté avant toute écriture.
 *
 * @since 2.7.0
 * @author Kwaite
 */
class AdminServiceIntegrationTest extends AbstractWebIntegrationTest {

  private static NamedParameterJdbcTemplate jdbc;

  private AdminService service;

  @BeforeAll
  static void migrerBase() {
    final DriverManagerDataSource dataSource = new DriverManagerDataSource();
    dataSource.setDriverClassName("org.postgresql.Driver");
    dataSource.setUrl(postgres.getJdbcUrl());
    dataSource.setUsername(postgres.getUsername());
    dataSource.setPassword(postgres.getPassword());

    Flyway.configure().dataSource(dataSource).load().migrate();
    jdbc = new NamedParameterJdbcTemplate(dataSource);
  }

  @BeforeEach
  void setUp() {
    jdbc.update("DELETE FROM users", Map.of());
    jdbc.update("DELETE FROM spring_session", Map.of());
    final AdminModificationUtilisateurService modificationService =
        new AdminModificationUtilisateurService(
            jdbc, mock(LogAdminService.class), mock(EmailServiceAdmin.class));
    service =
        new AdminService(
            jdbc,
            mock(EmailService.class),
            mock(EmailServiceAdmin.class),
            mock(EmailServiceSecurite.class),
            mock(AdminUtilisateursListingService.class),
            modificationService,
            mock(LogAdminService.class),
            mock(VerificationRepository.class));
    service.setSelf(service);
  }

  private void insererAdmin(final String id) {
    jdbc.update(
        """
        INSERT INTO users (id, email, role, display_username)
        VALUES (:id, :email, CAST('admin' AS role_utilisateur), :id)
        """,
        Map.of("id", id, "email", id + "@test.fr"));
  }

  /**
   * combiner nom/email + rétrogradation imbriquerait initierRevocationAdminTransactionnel
   * (REQUIRES_NEW + SERIALIZABLE) dans la transaction déjà ouverte de modifierUtilisateur —
   * risque d'épuisement du pool HikariCP (incident v2.6.4). Vérifie avec une vraie connexion
   * qu'aucune écriture n'a lieu (ni le nom, ni le rôle) lorsque la combinaison est rejetée.
   */
  @Test
  void modifierUtilisateur_nomEtRetrogradationCombines_rejetteSansEcrireEnBase() {
    insererAdmin("admin1");
    insererAdmin("admin2");
    final RequeteModifierUtilisateur requete =
        new RequeteModifierUtilisateur("Nouveau Nom", null, "user", null, null);

    assertThrows(
        ErreurMetier.class, () -> service.modifierUtilisateur("admin2", requete, "admin1"));

    final String nomEnBase =
        jdbc.queryForObject(
            "SELECT display_username FROM users WHERE id = :id",
            Map.of("id", "admin2"),
            String.class);
    final String roleEnBase =
        jdbc.queryForObject(
            "SELECT role::text FROM users WHERE id = :id", Map.of("id", "admin2"), String.class);
    assertNotEquals("Nouveau Nom", nomEnBase);
    assertEquals("admin", roleEnBase);
  }

  @Test
  void modifierUtilisateur_seulementRetrogradation_rejetteSansEcrireEnBase() {
    insererAdmin("admin3");
    insererAdmin("admin4");
    final RequeteModifierUtilisateur requete =
        new RequeteModifierUtilisateur(null, null, "user", null, null);

    assertThrows(
        ErreurMetier.class, () -> service.modifierUtilisateur("admin4", requete, "admin3"));

    final Timestamp revocationLe =
        jdbc.queryForObject(
            "SELECT revocation_admin_le FROM users WHERE id = :id",
            Map.of("id", "admin4"),
            Timestamp.class);
    assertNull(revocationLe);
    final String roleEnBase =
        jdbc.queryForObject(
            "SELECT role::text FROM users WHERE id = :id", Map.of("id", "admin4"), String.class);
    assertEquals("admin", roleEnBase);
  }

  // Sans ligne user_config, le digest du worker ignorait le compte.
  @Test
  void creerUtilisateur_nouveauCompte_emailHebdomadaireDesArtistesParDefaut() {
    service.creerUtilisateur("invite@test.fr", "admin1", "https://exemple.fr");

    final Map<String, Object> config =
        jdbc.queryForMap(
            """
            SELECT uc.frequence_notifications::text AS frequence, uc.notif_artistes,
                   uc.notif_salles, uc.notif_artistes_push
            FROM user_config uc JOIN users u ON u.id = uc.user_id
            WHERE u.email = 'invite@test.fr'
            """,
            Map.of());
    assertEquals("hebdomadaire", config.get("frequence"));
    assertEquals(true, config.get("notif_artistes"));
    assertEquals(false, config.get("notif_salles"));
    assertEquals(false, config.get("notif_artistes_push"));
  }

  @Test
  void modifierUtilisateur_adresseChangee_revoqueSessionsEtLiens() {
    insererAdmin("admin7");
    insererAdmin("admin8");
    jdbc.update("UPDATE users SET username = 'admin8' WHERE id = 'admin8'", Map.of());
    jdbc.update(
        "INSERT INTO verifications (id, identifier, value, expires_at, created_at, updated_at)"
            + " SELECT 'v-adresse', 'reset:' || email, 'h', now() + interval '1 hour', now(),"
            + " now() FROM users WHERE id = 'admin8'",
        Map.of());
    jdbc.update(
        "INSERT INTO SPRING_SESSION (PRIMARY_ID, SESSION_ID, CREATION_TIME, LAST_ACCESS_TIME,"
            + " MAX_INACTIVE_INTERVAL, EXPIRY_TIME, PRINCIPAL_NAME) SELECT 'p', 'p', 0, 0, 60,"
            + " 9999999999999, username FROM users WHERE id = 'admin8'",
        Map.of());

    service.modifierUtilisateur(
        "admin8",
        new RequeteModifierUtilisateur(null, "nouvelle@test.fr", null, null, null),
        "admin7");

    assertEquals(
        0L,
        jdbc.queryForObject(
            "SELECT (SELECT count(*) FROM verifications WHERE id = 'v-adresse')"
                + " + (SELECT count(*) FROM SPRING_SESSION WHERE PRIMARY_ID = 'p')",
            Map.of(),
            Long.class));
  }

  @Test
  void supprimerUtilisateur_dernierAdminPermanent_refuseMemeParUnAdminRevoque() {
    insererAdmin("admin1");
    insererAdmin("admin2");
    jdbc.update(
        "UPDATE users SET revocation_admin_le = now() + interval '1 day' WHERE id = 'admin2'",
        Map.of());

    assertThrows(ErreurMetier.class, () -> service.supprimerUtilisateur("admin1", "admin2"));

    assertEquals(2, compterComptes());
  }

  // Les sessions ne tiennent au compte par aucune clé étrangère.
  @Test
  void supprimerUtilisateur_compteSimple_supprimeLeCompteEtSesSessions() {
    insererAdmin("admin1");
    jdbc.update(
        "INSERT INTO users (id, username, email, role)"
            + " VALUES ('u1', 'u1', 'u1@test.fr', CAST('user' AS role_utilisateur))",
        Map.of());
    jdbc.update(
        "INSERT INTO spring_session (primary_id, session_id, creation_time, last_access_time,"
            + " max_inactive_interval, expiry_time, principal_name)"
            + " VALUES ('p1', 's1', 0, 0, 60, 60, 'u1')",
        Map.of());

    service.supprimerUtilisateur("u1", "admin1");

    assertEquals(1, compterComptes());
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM spring_session WHERE principal_name = 'u1'",
            Map.of(),
            Integer.class));
  }

  private int compterComptes() {
    return jdbc.queryForObject("SELECT count(*) FROM users", Map.of(), Integer.class);
  }

  @Test
  void initierRevocationAdmin_deuxAdministrateurs_accepteUneSeuleFois() {
    insererAdmin("a1");
    insererAdmin("a2");
    final AdminRevocationService revocation =
        new AdminRevocationService(
            jdbc, mock(EmailServiceAdmin.class), mock(LogAdminService.class));
    revocation.setSelf(revocation);

    revocation.initierRevocationAdmin("a2", "a1");

    assertEquals(
        409,
        assertThrows(ErreurMetier.class, () -> revocation.initierRevocationAdmin("a1", "a2"))
            .getStatus());
  }

  @Test
  void verrouillerCompte_seulAutreAdministrateurDejaVerrouille_refuse() {
    insererAdmin("a1");
    insererAdmin("a2");
    service.verrouillerCompte("a2", "a1");

    assertEquals(
        409,
        assertThrows(ErreurMetier.class, () -> service.verrouillerCompte("a1", "a2")).getStatus());
  }
}
