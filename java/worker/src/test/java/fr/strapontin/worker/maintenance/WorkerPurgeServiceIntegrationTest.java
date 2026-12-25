/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.maintenance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import fr.strapontin.worker.notification.EmailCompteService;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Sélection réelle des comptes relancés pour inactivité par {@link WorkerPurgeService}.
 *
 * @since 3.0.2
 * @author Kwaite
 */
class WorkerPurgeServiceIntegrationTest extends AbstractWorkerIntegrationTest {

  // Le bean réel échoue au démarrage sans TICKETMASTER_API_KEY en base.
  @MockitoBean private TicketmasterSource ticketmasterSourceIgnore;
  @MockitoBean private EmailCompteService emailCompteService;

  @Autowired private NamedParameterJdbcTemplate jdbc;
  @Autowired private WorkerPurgeService service;

  @Test
  void
      executerGererComptesInactifs_comptesVariesEnActivite_neRelanceQueLesComptesActivesInactifsDate() {
    creerCompte("inactif", ilYA(210), false);
    creerCompte("actif", ilYA(1), false);
    creerCompte("sansDate", null, false);
    creerCompte("invite", ilYA(210), true);
    when(emailCompteService.envoyerRelanceInactivite(anyString(), anyInt())).thenReturn(true);

    service.executerGererComptesInactifs();

    assertEquals(
        List.of("inactif"),
        jdbc.queryForList(
            "SELECT id FROM users WHERE purge_le IS NOT NULL ORDER BY id", Map.of(), String.class));
    assertEquals(
        List.of("info"),
        jdbc.queryForList(
            "SELECT niveau FROM logs_admin WHERE source = 'purge-comptes'",
            Map.of(),
            String.class));
  }

  @Test
  void executerGererComptesInactifs_vagueDeRelances_signaleEnWarn() {
    for (int i = 0; i < WorkerPurgeService.SEUIL_VAGUE_COMPTES; i++) {
      creerCompte("inactif" + i, ilYA(210), false);
    }
    when(emailCompteService.envoyerRelanceInactivite(anyString(), anyInt())).thenReturn(true);

    service.executerGererComptesInactifs();

    assertEquals(
        List.of("warn"),
        jdbc.queryForList(
            "SELECT niveau FROM logs_admin WHERE source = 'purge-comptes'",
            Map.of(),
            String.class));
  }

  // Un invité relancé garde son nouveau lien : il n'est supprimé qu'une fois tous ses liens
  // expirés, jamais le lendemain de la relance.
  @Test
  void executerGererInvitesExpires_inviteRelance_conserveJusquALExpirationDuNouveauLien() {
    creerInvite("relance", ilYA(8), null);
    creerInvite("expire", ilYA(20), ilYA(14));
    lienInvitation("expire@test.fr", ilYA(7));
    jdbc.update(
        "INSERT INTO invitations_utilisateurs (parrain_id, email, token_hash, expire_le)"
            + " VALUES ('relance', 'Expire@test.fr', 'h1', now()),"
            + " ('relance', 'autre@test.fr', 'h2', now())",
        Map.of());
    when(emailCompteService.envoyerRelanceInvitation(anyString(), anyString(), any()))
        .thenReturn(true);

    service.executerGererInvitesExpires();

    assertEquals(
        List.of("relance"),
        jdbc.queryForList("SELECT id FROM users ORDER BY id", Map.of(), String.class));
    assertEquals(
        List.of("autre@test.fr"),
        jdbc.queryForList("SELECT email FROM invitations_utilisateurs", Map.of(), String.class));
    // Le lien est créé avant l'envoi : seul l'envoi prouve la relance.
    verify(emailCompteService)
        .envoyerRelanceInvitation(eq("relance@test.fr"), contains("/reset-password?token="), any());
    verify(emailCompteService, never())
        .envoyerRelanceInvitation(eq("expire@test.fr"), anyString(), any());
  }

  @Test
  void executerGererInvitesExpires_invitationsPerimeesDepuisTrenteJours_sontEffacees() {
    creerCompte("parrain", ilYA(1), false);
    creerInvitation("expiree", ilYA(31), null, null);
    creerInvitation("annulee", ilYA(-5), ilYA(31), null);
    creerInvitation("recente", ilYA(29), null, null);
    creerInvitation("activee", ilYA(90), null, ilYA(90));

    service.executerGererInvitesExpires();

    assertEquals(
        List.of("activee", "recente"),
        jdbc.queryForList(
            "SELECT token_hash FROM invitations_utilisateurs ORDER BY token_hash",
            Map.of(),
            String.class));
  }

  private void creerInvitation(
      final String nom,
      final Timestamp expireLe,
      final Timestamp annuleeLe,
      final Timestamp activeLe) {
    jdbc.update(
        "INSERT INTO invitations_utilisateurs"
            + " (parrain_id, email, token_hash, expire_le, annulee_le, active_le)"
            + " VALUES ('parrain', :nom || '@test.fr', :nom, :expireLe, :annuleeLe, :activeLe)",
        new MapSqlParameterSource()
            .addValue("nom", nom)
            .addValue("expireLe", expireLe, Types.TIMESTAMP)
            .addValue("annuleeLe", annuleeLe, Types.TIMESTAMP)
            .addValue("activeLe", activeLe, Types.TIMESTAMP));
  }

  @Test
  void executerGererComptesInactifs_envoiEchoue_neProgrammePasLaPurge() {
    creerCompte("inactif", ilYA(210), false);

    service.executerGererComptesInactifs();

    assertEquals(
        List.of(),
        jdbc.queryForList(
            "SELECT id FROM users WHERE purge_le IS NOT NULL", Map.of(), String.class));
  }

  @Test
  void executerGererInvitesExpires_envoiEchoue_relanceRetenteeEtCompteConserve() {
    creerInvite("relance", ilYA(20), null);

    service.executerGererInvitesExpires();

    assertEquals(
        List.of("relance"),
        jdbc.queryForList(
            "SELECT id FROM users WHERE relance_invitation_envoyee_le IS NULL",
            Map.of(),
            String.class));
  }

  @Test
  void executerGererComptesInactifs_envoiEchoue_signaleUneErreurAuJournal() {
    creerCompte("inactif", ilYA(210), false);

    service.executerGererComptesInactifs();

    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM logs_admin WHERE niveau = 'error' AND source = 'purge-comptes'",
            Map.of(),
            Integer.class));
  }

  private void creerInvite(final String id, final Timestamp creeLe, final Timestamp relanceLe) {
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials, created_at,"
            + " relance_invitation_envoyee_le) VALUES (:id, :id, :email, true, :creeLe,"
            + " :relanceLe)",
        new MapSqlParameterSource()
            .addValue("id", id)
            .addValue("email", id + "@test.fr")
            .addValue("creeLe", creeLe, Types.TIMESTAMP)
            .addValue("relanceLe", relanceLe, Types.TIMESTAMP));
  }

  private void lienInvitation(final String email, final Timestamp expireLe) {
    jdbc.update(
        "INSERT INTO verifications (id, identifier, value, expires_at, created_at, updated_at)"
            + " VALUES (gen_random_uuid()::text, :identifiant, 'x', :expireLe, now(), now())",
        new MapSqlParameterSource()
            .addValue("identifiant", "invite:" + email)
            .addValue("expireLe", expireLe, Types.TIMESTAMP));
  }

  @Test
  void executerPurgerSalles_salleOrphelineAvecLieux_traceLesLieuxSupprimes() {
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES ('orpheline', 'Orpheline',"
            + " 'orpheline')",
        Map.of());
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe)"
            + " SELECT id, 'eventim', 'internal:orpheline' FROM salles",
        Map.of());

    service.executerPurgerSalles();

    assertEquals(
        List.of("lieux supprimés avec leurs salles orphelines : 1"),
        jdbc.queryForList(
            "SELECT message FROM logs_admin WHERE source = 'purger-salles'",
            Map.of(),
            String.class));
  }

  @Test
  void executerPurgerSalles_parenteOrphelineAvecSousSalle_laGardeEtPurgeLesAutres() {
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES ('parente', 'Parente', 'parente')",
        Map.of());
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, salle_parent_id)"
            + " SELECT 'sous-salle', 'Sous-salle', 'sous salle', id FROM salles"
            + " WHERE salle_cle = 'parente'",
        Map.of());
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials)"
            + " VALUES ('utilisateur-test', 'utilisateur-test', 'utilisateur-test@test.fr', false)",
        Map.of());
    jdbc.update(
        "INSERT INTO user_salles (user_id, salle_id) SELECT 'utilisateur-test', id FROM salles"
            + " WHERE salle_cle = 'sous-salle'",
        Map.of());
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES ('orpheline', 'Orpheline',"
            + " 'orpheline')",
        Map.of());

    service.executerPurgerSalles();

    assertEquals(
        List.of("parente", "sous-salle"),
        jdbc.queryForList(
            "SELECT salle_cle FROM salles ORDER BY salle_cle", Map.of(), String.class));
  }

  private static Timestamp ilYA(final int jours) {
    return Timestamp.from(Instant.now().minus(Duration.ofDays(jours)));
  }

  private void creerCompte(
      final String id, final Timestamp derniereConnexion, final boolean invite) {
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials, derniere_connexion_le)"
            + " VALUES (:id, :id, :email, :invite, :derniereConnexion)",
        new MapSqlParameterSource()
            .addValue("id", id)
            .addValue("email", id + "@test.fr")
            .addValue("invite", invite)
            .addValue("derniereConnexion", derniereConnexion, Types.TIMESTAMP));
  }

  private void evenementTresAbsent(final String artiste, final boolean maintenu) {
    jdbc.update(
        "INSERT INTO evenements (artiste_norm, date, salle_norm, absences_consecutives,"
            + " maintenu_le) VALUES (:artiste, CURRENT_DATE + 30, 'salle', 60,"
            + " CASE WHEN :maintenu THEN now() END)",
        Map.of("artiste", artiste, "maintenu", maintenu));
  }

  // Rabah Asma : séance réelle que sa billetterie ne renvoie plus, conservée par un admin.
  @Test
  void executerPurgerConcertsNonConfirmes_seanceMaintenue_neEstPlusSignaleeASupprimer() {
    evenementTresAbsent("rabah asma", true);
    evenementTresAbsent("annule", false);

    service.executerPurgerConcertsNonConfirmes();

    assertEquals(
        List.of("annule"),
        jdbc.queryForList(
            "SELECT artiste_norm FROM evenements WHERE suppression_suggeree_le IS NOT NULL",
            Map.of(),
            String.class));
  }

  @Test
  void executerGererComptesInactifs_administrateur_nEstNiRelanceNiSupprime() {
    creerCompte("admin-inactif", ilYA(210), false);
    creerCompte("admin-marque", ilYA(210), false);
    jdbc.update("UPDATE users SET role = 'admin'", Map.of());
    jdbc.update(
        "UPDATE users SET purge_le = now() - interval '1 day' WHERE id = 'admin-marque'", Map.of());

    service.executerGererComptesInactifs();

    assertEquals(
        List.of("admin-inactif", "admin-marque"),
        jdbc.queryForList("SELECT id FROM users ORDER BY id", Map.of(), String.class));
    verify(emailCompteService, never()).envoyerRelanceInactivite(anyString(), anyInt());
  }

  private void creerEvenement(
      final String nom, final LocalDate date, final int absences, final boolean rattache) {
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES ('purge', 'Purge', 'purge')"
            + " ON CONFLICT DO NOTHING",
        Map.of());
    jdbc.update(
        "INSERT INTO evenements (artiste_norm, date, absences_consecutives, salle_id, updated_at, salle_norm)"
            + " VALUES (:nom, :date, :absences,"
            + " CASE WHEN :rattache THEN (SELECT id FROM salles WHERE salle_cle = 'purge') END,"
            + " now() - interval '400 days', 'purge')",
        new MapSqlParameterSource()
            .addValue("nom", nom)
            .addValue("date", date)
            .addValue("absences", absences)
            .addValue("rattache", rattache));
  }

  private List<String> evenements(final String condition) {
    return jdbc.queryForList(
        "SELECT artiste_norm FROM evenements WHERE " + condition + " ORDER BY 1",
        Map.of(),
        String.class);
  }

  @Test
  void executerPurgerConcerts_seulsLesPassesDepuisPlusDeSeptJoursSontSupprimes() {
    creerEvenement("vieux", LocalDate.now().minusDays(9), 0, true);
    creerEvenement("recent", LocalDate.now().minusDays(5), 0, true);
    creerEvenement("futur", LocalDate.now().plusDays(30), 0, true);

    service.executerPurgerConcerts();

    assertEquals(List.of("futur", "recent"), evenements("true"));
  }

  @Test
  void executerPurgerConcertsNonConfirmes_signaleSansSupprimerEtEpargneLesMaintenus() {
    final LocalDate futur = LocalDate.now().plusDays(30);
    creerEvenement("absent", futur, 1000, true);
    creerEvenement("maintenu", futur, 1000, true);
    creerEvenement("vu", futur, 0, true);
    jdbc.update(
        "UPDATE evenements SET maintenu_le = now() WHERE artiste_norm = 'maintenu'", Map.of());

    service.executerPurgerConcertsNonConfirmes();

    assertEquals(List.of("absent"), evenements("suppression_suggeree_le IS NOT NULL"));
    assertEquals(3, evenements("true").size());
  }

  @Test
  void executerPurgerConcertsNonConfirmes_salleDontPlusRienNEstRenvoye_neProposeRien() {
    final LocalDate futur = LocalDate.now().plusDays(30);
    creerEvenement("premiere", futur, 60, true);
    creerEvenement("deuxieme", futur.plusDays(1), 60, true);
    creerEvenement("troisieme", futur.plusDays(2), 6, true);
    jdbc.update(
        "UPDATE evenements SET suppression_suggeree_le = now() WHERE artiste_norm = 'premiere'",
        Map.of());

    service.executerPurgerConcertsNonConfirmes();

    assertEquals(List.of(), evenements("suppression_suggeree_le IS NOT NULL"));
  }

  @Test
  void executerPurgerConcertsHorsPortee_seulsLesEvenementsSansSalleNiArtisteSontSignales() {
    final LocalDate futur = LocalDate.now().plusDays(30);
    creerEvenement("orphelin", futur, 0, false);
    creerEvenement("rattache", futur, 0, true);

    service.executerPurgerConcertsHorsPortee();

    assertEquals(List.of("orphelin"), evenements("suppression_suggeree_le IS NOT NULL"));
    assertEquals(2, evenements("true").size());
  }
}
