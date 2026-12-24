/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import fr.strapontin.worker.ConfigServiceWorker;
import fr.strapontin.worker.LogsAdminWorker;
import fr.strapontin.worker.quota.GestionQuotaResendWorker;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * Service de notification digest (email + push VAPID) pour le worker —
 * lit les {@code user_matches} non notifiés, groupe par utilisateur,
 * envoie et met à jour {@code notifie_le}. Canal ignoré sans erreur si
 * clé/quota absent ({@link GestionQuotaResendWorker} pour Resend).
 * @since 2.0.0
 * @author Kwaite
 */
@Service
public class NotificationDigestService {

  private static final Logger LOG = LoggerFactory.getLogger(NotificationDigestService.class);

  private final NotificationPushDigestService pushDigestService;
  private final NotificationEmailDigestService emailDigestService;
  private final MatchesNonNotifiesLoader matchesLoader;
  private final NotificationDigestStats stats;

  /**
   * Constructeur Spring — : les fabriques Resend/PushService ne sont
   * explicitement annotées {@code @Autowired} que sur ce constructeur, sans
   * quoi Spring ne peut pas déterminer lequel des deux constructeurs utiliser
   * dès qu'il en existe plus d'un.
   */
  @Autowired
  public NotificationDigestService(
      final ConfigServiceWorker configService,
      final NamedParameterJdbcTemplate jdbc,
      final ObjectMapper jackson,
      final LogsAdminWorker logsAdminWorker,
      final GestionQuotaResendWorker gestionQuotaResendWorker) {
    this(
        configService,
        jdbc,
        jackson,
        logsAdminWorker,
        gestionQuotaResendWorker,
        FabriqueResend.parDefaut(),
        FabriquePushService.parDefaut());
  }

  /**
   * Constructeur de test — permet d'injecter des fabriques Resend/PushService
   * mockables pour exercer le chemin nominal de succès de l'envoi email/push.
   */
  /* package-private : instancié uniquement par Spring et les tests du même
   * package. */
  NotificationDigestService(
      final ConfigServiceWorker configService,
      final NamedParameterJdbcTemplate jdbc,
      final ObjectMapper jackson,
      final LogsAdminWorker logsAdminWorker,
      final GestionQuotaResendWorker gestionQuotaResendWorker,
      final FabriqueResend fabriqueResend,
      final FabriquePushService fabriquePushService) {
    this(
        configService,
        jdbc,
        jackson,
        logsAdminWorker,
        gestionQuotaResendWorker,
        new Fabriques(fabriqueResend, fabriquePushService, Clock.systemUTC()));
  }

  /**
   * Fabriques d'envoi et horloge : la plage silencieuse du push dépend de
   * l'heure, un test ne doit pas en dépendre.
   */
  /* package-private : utilisé par les tests du même package. */
  record Fabriques(FabriqueResend resend, FabriquePushService push, Clock horloge) {}

  /**
   * Constructeur de test avec horloge.
   */
  /* package-private : instancié uniquement par les tests du même package. */
  NotificationDigestService(
      final ConfigServiceWorker configService,
      final NamedParameterJdbcTemplate jdbc,
      final ObjectMapper jackson,
      final LogsAdminWorker logsAdminWorker,
      final GestionQuotaResendWorker gestionQuotaResendWorker,
      final Fabriques fabriques) {
    this.pushDigestService =
        new NotificationPushDigestService(
            configService, jdbc, logsAdminWorker, fabriques.push(), fabriques.horloge());
    this.emailDigestService =
        new NotificationEmailDigestService(
            configService, gestionQuotaResendWorker, fabriques.resend(), jdbc);
    this.matchesLoader = new MatchesNonNotifiesLoader(jdbc);
    this.stats = new NotificationDigestStats(jdbc, jackson);
  }

  /** Données d'un concert pour le digest. */
  public record ConcertNotif(
      String artiste,
      String date,
      String salle,
      String ville,
      String url,
      String concertId,
      String artisteNorm,
      String source,
      String statut,
      boolean dateAConfirmer) {}

  /* package-private : type de retour interne, utilisé par
   * NotificationPushDigestService (même package). */
  record ConfigNotifUser(
      boolean notifArtistes,
      boolean notifSalles,
      boolean notifArtistesPush,
      boolean notifSallesPush,
      String frequenceNotifications,
      boolean canalPerdu,
      String causeCanalPerdu) {}

  /**
   * Parcourt les matches non notifiés pour une fréquence donnée, envoie le
   * digest, met à jour {@code notifie_le} .
   *
   * @param frequence {@code "temps_reel"} (après chaque recalcul),
   *     {@code "quotidien"} (cron 12h) ou {@code "hebdomadaire"} (dimanche 12h)
   */
  public void executerDigest(final String frequence) {
    matchesLoader.sansConcurrence(() -> envoyerDigestFrequence(frequence));
  }

  private void envoyerPushRetenus() {
    final int utilisateurs = pushDigestService.envoyerDifferes();
    pushDigestService.remonterBilanPush();
    LOG.info("notifier:digest — push retenus envoyés, utilisateurs={}", utilisateurs);
  }

  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void envoyerDigestFrequence(final String frequence) {
    LOG.info("notifier:digest démarré frequence={}", frequence);
    final long debut = System.currentTimeMillis();
    int nbUtilisateurs = 0;
    int nbMatchesNotifies = 0;
    int nbEmailsOk = 0;
    int nbPushOk = 0;
    int nbErreurs = 0;
    String erreur = null;

    try {
      final MatchesNonNotifiesLoader.MatchesGroupes groupes = matchesLoader.charger(frequence);
      for (final Map.Entry<String, List<ConcertNotif>> entree :
          groupes.parUtilisateur().entrySet()) {
        final BilanDigestUtilisateur bilan =
            traiterDigestUtilisateur(entree.getKey(), entree.getValue(), groupes);
        nbEmailsOk += bilan.emailOk() ? 1 : 0;
        nbPushOk += bilan.pushOk() ? 1 : 0;
        nbErreurs += bilan.erreur() ? 1 : 0;
        nbMatchesNotifies += bilan.matchesNotifies();
        nbUtilisateurs++;
      }
    } catch (Exception e) {
      erreur = e.getMessage();
      LOG.error("notifier:digest échoué", e);
    } finally {
      enregistrerStat(System.currentTimeMillis() - debut, nbMatchesNotifies, erreur);
      logAdminDigest(nbEmailsOk, nbPushOk, nbErreurs);
      pushDigestService.remonterBilanPush();
      LOG.info("notifier:digest terminé users={} concerts={}", nbUtilisateurs, nbMatchesNotifies);
    }
  }

  /**
   * Envoie à 7 h les push retenus pendant la plage silencieuse (22 h à 7 h,
   * heure de Paris).
   */
  public void envoyerPushDifferes() {
    matchesLoader.sansConcurrence(this::envoyerPushRetenus);
  }

  /**
   * Bilan de l'envoi du digest à un utilisateur (extrait de
   * {@link #executerDigest} ).
   *
   * @param matchesNotifies nombre de matches marqués notifiés pour cet
   *     utilisateur
   */
  private record BilanDigestUtilisateur(
      boolean emailOk, boolean pushOk, boolean erreur, int matchesNotifies) {}

  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private BilanDigestUtilisateur traiterDigestUtilisateur(
      final String userId,
      final List<ConcertNotif> concerts,
      final MatchesNonNotifiesLoader.MatchesGroupes groupes) {
    List<String> concertIdsNotifies = List.of();
    boolean emailOk = false;
    boolean pushOk = false;
    boolean erreur = false;
    boolean sansCanal = false;
    ResultatDigest resultat = null;
    try {
      final ResultatDigest res = envoyerDigest(userId, concerts, groupes);
      emailOk = res.emailOk();
      pushOk = res.pushOk();
      sansCanal =
          res.sansCanal(
              pushDigestService.serviceDisponible() && pushDigestService.aUnAbonnement(userId),
              emailDigestService.serviceDisponible());
      // Seuls les concerts du canal en succès sont marqués notifiés : ne pas
      // marquer à tort ceux du canal en échec d'un digest mixte.
      concertIdsNotifies = res.concertIdsNotifies();
      resultat = res;
    } catch (Exception e) {
      erreur = true;
      LOG.error("notifier:digest erreur envoi pour user={} : {}", userId, e.getMessage());
    }
    final int matchesNotifies;
    if (concertIdsNotifies.isEmpty() && sansCanal) {
      LOG.info("notifier:digest — aucun canal joignable pour user={}", userId);
      matchesNotifies = 0;
    } else if (concertIdsNotifies.isEmpty()) {
      LOG.warn(
          "notifier:digest — notification échouée pour user={}, notification_envoyee_le non mis"
              + " à jour",
          userId);
      matchesNotifies = 0;
    } else {
      matchesNotifies = matchesLoader.marquerNotifies(userId, concertIdsNotifies);
      retenirCanalEnEchec(userId, resultat);
    }
    return new BilanDigestUtilisateur(emailOk, pushOk, erreur, matchesNotifies);
  }

  // Un canal en échec alors que l'autre a livré reste dû, et lui seul.
  private void retenirCanalEnEchec(final String userId, final ResultatDigest res) {
    if (!res.emailOk() && !res.concertsEmail().isEmpty()) {
      matchesLoader.retenirCanalEnEchec(userId, ids(res.concertsEmail()), CanauxDigest.Canal.EMAIL);
    }
    if (!res.pushOk()
        && !res.concertsPush().isEmpty()
        && pushDigestService.serviceDisponible()
        && pushDigestService.aUnAbonnement(userId)) {
      matchesLoader.retenirCanalEnEchec(userId, ids(res.concertsPush()), CanauxDigest.Canal.PUSH);
    }
  }

  private static List<String> ids(final List<ConcertNotif> concerts) {
    return concerts.stream().map(ConcertNotif::concertId).toList();
  }

  private ResultatDigest envoyerDigest(
      final String userId,
      final List<ConcertNotif> concerts,
      final MatchesNonNotifiesLoader.MatchesGroupes groupes) {
    final String email = groupes.emailsUtilisateurs().get(userId);
    final ConfigNotifUser config = groupes.configsUtilisateurs().get(userId);
    // « Jamais » coupe emails et push.
    final boolean notificationsActives = !"jamais".equals(config.frequenceNotifications());
    final List<ConcertNotif> concertsEmail =
        notificationsActives
            ? CanauxDigest.concertsDuCanal(
                CanauxDigest.restantDus(userId, concerts, groupes, CanauxDigest.Canal.EMAIL),
                config.notifArtistes(),
                config.notifSalles())
            : List.of();
    final List<ConcertNotif> concertsPush =
        notificationsActives
            ? CanauxDigest.concertsDuCanal(
                CanauxDigest.restantDus(userId, concerts, groupes, CanauxDigest.Canal.PUSH),
                config.notifArtistesPush(),
                config.notifSallesPush())
            : List.of();
    final boolean emailOk = emailDigestService.envoyerEmail(userId, email, concertsEmail, config);
    final boolean pushOk = envoyerPushSansEchec(userId, concertsPush);
    return new ResultatDigest(emailOk, pushOk, concertsEmail, concertsPush);
  }

  // L'email est peut-être parti : une panne du push ne doit pas le faire renvoyer.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private boolean envoyerPushSansEchec(final String userId, final List<ConcertNotif> concerts) {
    try {
      return pushDigestService.envoyerPush(userId, concerts);
    } catch (Exception e) {
      LOG.error("notifier:digest push en échec pour user={} : {}", userId, e.getMessage());
      return false;
    }
  }

  private void logAdminDigest(final int nbEmails, final int nbPush, final int nbErreurs) {
    stats.logAdminDigest(nbEmails, nbPush, nbErreurs);
  }

  private void enregistrerStat(final long dureeMs, final int nbNotifies, final String erreur) {
    stats.enregistrerStat(dureeMs, nbNotifies, erreur);
  }

  /* package-private : appelé par
   * NotificationPushDigestService/EmailDigestTemplate (même package). */
  static String formaterDate(final String dateIso) {
    return NotificationDigestStats.formaterDate(dateIso);
  }
}
