/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import static org.assertj.core.api.Assertions.assertThat;

import fr.strapontin.core.GenerateurSecrets;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Cycle de vie des comptes et des sessions, de bout en bout sur HTTP :
 * filtres, sécurité et sessions JDBC réels, hors profil {@code dev}.
 *
 * @since 3.2.7
 * @author Kwaite
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"app.cookie.secure=false", "management.server.port=0"})
class ComptesSessionsIntegrationTest extends AbstractWebIntegrationTest {

  private static final String MOT_DE_PASSE = "Motdepasse-de-test-2026!";

  @DynamicPropertySource
  static void proprietes(final DynamicPropertyRegistry registre) {
    registre.add("spring.datasource.url", postgres::getJdbcUrl);
    registre.add("spring.datasource.username", postgres::getUsername);
    registre.add("spring.datasource.password", postgres::getPassword);
    registre.add("APP_CONFIG_SECRET", () -> "0123456789abcdef".repeat(4));
  }

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private PasswordEncoder encodeur;

  @Test
  void jetonInvitation_apresMotDePasseOublie_neReprendPasLeCompte() throws Exception {
    creerCompte("cycle.cible", "user");
    enregistrerJeton("jeton-invitation", "invite:cycle.cible@test.fr");
    enregistrerJeton("jeton-reset", "reset:cycle.cible@test.fr");
    reinitialiser("jeton-reset", null);

    final HttpResponse<String> reponse = reinitialiser("jeton-invitation", "cycle.intrus");

    assertThat(reponse.statusCode()).isEqualTo(400);
    assertThat(
            jdbc.queryForObject(
                "SELECT username FROM users WHERE email = 'cycle.cible@test.fr'", String.class))
        .isEqualTo("cycle.cible");
  }

  @Test
  void jetonInvitation_surCompteDejaActive_estRefuse() throws Exception {
    creerCompte("cycle.actif", "user");
    enregistrerJeton("jeton-residuel", "invite:cycle.actif@test.fr");

    assertThat(reinitialiser("jeton-residuel", "cycle.autre").statusCode()).isEqualTo(400);
  }

  @Test
  void suppressionParUnAdmin_fermeLesSessionsDuCompte() throws Exception {
    creerCompte("cycle.admin", "admin");
    final String idSupprime = creerCompte("cycle.supprime", "user");
    final HttpClient utilisateur = connecter("cycle.supprime");
    final HttpClient admin = connecter("cycle.admin");

    final String adresse = "/api/admin/utilisateurs/" + idSupprime;
    assertThat(appel(admin, "DELETE", adresse, "{\"motDePasse\":\"faux\"}").statusCode())
        .isEqualTo(422);
    final String preuve = "{\"motDePasse\":\"" + MOT_DE_PASSE + "\"}";
    assertThat(appel(admin, "DELETE", adresse, preuve).statusCode()).isEqualTo(200);

    assertThat(appel(utilisateur, "GET", "/api/artistes", null).statusCode()).isEqualTo(401);
  }

  @Test
  void changementIdentifiant_fermeLesAutresSessionsEtGardeLaCourante() throws Exception {
    creerCompte("cycle.ancien", "user");
    final HttpClient courant = connecter("cycle.ancien");
    final HttpClient autre = connecter("cycle.ancien");

    final HttpResponse<String> reponse =
        appel(
            courant,
            "PATCH",
            "/api/user/identifiant",
            "{\"identifiant\":\"cycle.nouveau\",\"motDePasse\":\"" + MOT_DE_PASSE + "\"}");

    assertThat(reponse.statusCode()).isEqualTo(200);
    assertThat(appel(courant, "GET", "/api/user/profile", null).statusCode()).isEqualTo(200);
    assertThat(appel(autre, "GET", "/api/user/profile", null).statusCode()).isEqualTo(401);
    assertThat(
            jdbc.queryForList(
                "SELECT principal_name FROM spring_session WHERE principal_name"
                    + " IN ('cycle.ancien', 'cycle.nouveau')",
                String.class))
        .containsExactly("cycle.nouveau");
  }

  @Test
  void cheminEncode_origineTierce_resteBloqueParLaProtectionCsrf() throws Exception {
    creerCompte("cycle.csrf", "user");
    final HttpClient utilisateur = connecter("cycle.csrf");
    final HttpRequest requete =
        HttpRequest.newBuilder(uri("/%61pi/salles/rate-limits/signalement"))
            .header("Origin", "https://autre.example")
            .DELETE()
            .build();

    assertThat(utilisateur.send(requete, HttpResponse.BodyHandlers.ofString()).statusCode())
        .isEqualTo(403);
  }

  @Test
  void routesDeDev_horsProfilDev_nExistentPas() throws Exception {
    creerCompte("cycle.dev", "admin");
    final HttpClient admin = connecter("cycle.dev");

    assertThat(appel(admin, "DELETE", "/api/admin/invitations/envois", null).statusCode())
        .isIn(404, 405);
    assertThat(appel(admin, "DELETE", "/api/salles/rate-limits/signalement", null).statusCode())
        .isIn(404, 405);
  }

  @Test
  void identifiantOuTypeDeContenuInvalide_donneUneErreurCliente() throws Exception {
    creerCompte("cycle.erreur", "user");
    final HttpClient utilisateur = connecter("cycle.erreur");
    final HttpRequest texte =
        HttpRequest.newBuilder(uri("/api/user/identifiant"))
            .header("X-Requested-With", "strapontin")
            .header("Content-Type", "text/plain")
            .method("PATCH", HttpRequest.BodyPublishers.ofString("x"))
            .build();

    assertThat(appel(utilisateur, "DELETE", "/api/salles/abc", null).statusCode()).isEqualTo(400);
    assertThat(utilisateur.send(texte, HttpResponse.BodyHandlers.ofString()).statusCode())
        .isEqualTo(415);
  }

  private String creerCompte(final String identifiant, final String role) {
    final String id = UUID.randomUUID().toString();
    jdbc.update(
        "INSERT INTO users (id, email, email_verified, role, username, display_username,"
            + " must_change_credentials, created_at, updated_at)"
            + " VALUES (?, ?, true, CAST(? AS role_utilisateur), ?, ?, false, now(), now())",
        id,
        identifiant + "@test.fr",
        role,
        identifiant,
        identifiant);
    jdbc.update("INSERT INTO user_config (user_id) VALUES (?) ON CONFLICT DO NOTHING", id);
    jdbc.update(
        "INSERT INTO accounts (id, account_id, provider_id, user_id, password, created_at,"
            + " updated_at) VALUES (?, ?, 'credential', ?, ?, now(), now())",
        UUID.randomUUID().toString(),
        id,
        id,
        encodeur.encode(MOT_DE_PASSE));
    return id;
  }

  private void enregistrerJeton(final String jeton, final String cible) {
    jdbc.update(
        "INSERT INTO verifications (id, identifier, value, expires_at, created_at, updated_at)"
            + " VALUES (?, ?, ?, now() + interval '1 day', now(), now())",
        UUID.randomUUID().toString(),
        cible,
        GenerateurSecrets.sha256Hex(jeton));
  }

  private HttpResponse<String> reinitialiser(final String jeton, final String identifiant)
      throws IOException, InterruptedException {
    final String champ = identifiant == null ? "" : "\"identifiant\":\"" + identifiant + "\",";
    return appel(
        client(),
        "POST",
        "/api/auth/reset-password",
        "{\"token\":\"" + jeton + "\"," + champ + "\"motDePasse\":\"" + MOT_DE_PASSE + "\"}");
  }

  private static HttpClient client() {
    return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
  }

  private HttpClient connecter(final String identifiant) throws IOException, InterruptedException {
    final HttpClient client = client();
    final HttpResponse<String> reponse =
        appel(
            client,
            "POST",
            "/api/auth/login",
            "{\"identifiant\":\"" + identifiant + "\",\"motDePasse\":\"" + MOT_DE_PASSE + "\"}");
    assertThat(reponse.statusCode()).isEqualTo(200);
    return client;
  }

  private URI uri(final String chemin) {
    return URI.create("http://localhost:" + port + chemin);
  }

  private HttpResponse<String> appel(
      final HttpClient client, final String methode, final String chemin, final String corps)
      throws IOException, InterruptedException {
    final HttpRequest requete =
        HttpRequest.newBuilder(uri(chemin))
            .header("Content-Type", "application/json")
            .header("X-Requested-With", "strapontin")
            .method(
                methode,
                corps == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(corps))
            .build();
    return client.send(requete, HttpResponse.BodyHandlers.ofString());
  }
}
