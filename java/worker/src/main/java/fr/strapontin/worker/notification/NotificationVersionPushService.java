/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import fr.strapontin.core.ClientWebPush;
import fr.strapontin.core.UtilitairesChaine;
import fr.strapontin.worker.ConfigServiceWorker;
import fr.strapontin.worker.LogsAdminWorker;
import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Envoi push VAPID "nouvelle version disponible" — automatique chaque jour à
 * 11h (une seule annonce par version et par utilisateur) ou sur action admin,
 * distinct du digest de matching ({@link NotificationPushDigestService}),
 * avec la même règle de révocation des appareils en échec.
 * @since 3.0.0
 * @author Kwaite
 */
@Service
public class NotificationVersionPushService {

  private static final String SOURCE_LOGS = "push";
  private static final Logger LOG = LoggerFactory.getLogger(NotificationVersionPushService.class);

  private final ConfigServiceWorker configService;
  private final NamedParameterJdbcTemplate jdbc;
  private final LogsAdminWorker logsAdminWorker;
  private final FabriquePushService fabriquePushService;
  private final EnvoiPushAbonnement envoi;
  private final Clock horloge;

  /**
   * Constructeur Spring — {@code FabriquePushService} n'est jamais un bean
   * géré, la fabrique réelle ({@code ClientWebPush::new}) est fournie en dur
   * ici, même pattern que {@link NotificationDigestService}.
   * @param configService lecture des clés VAPID/PUBLIC_BASE_URL
   * @param jdbc accès JDBC
   * @param logsAdminWorker journalisation du bilan d'envoi
   */
  @Autowired
  public NotificationVersionPushService(
      final ConfigServiceWorker configService,
      final NamedParameterJdbcTemplate jdbc,
      final LogsAdminWorker logsAdminWorker) {
    this(configService, jdbc, logsAdminWorker, ClientWebPush::new, Clock.systemUTC());
  }

  /**
   * Constructeur de test — permet d'injecter une fabrique push mockable.
   * @param configService lecture des clés VAPID/PUBLIC_BASE_URL
   * @param jdbc accès JDBC
   * @param logsAdminWorker journalisation du bilan d'envoi
   * @param fabriquePushService fabrique du client push VAPID
   * @param horloge heure courante, pour la plage silencieuse
   */
  /* package-private : instancié uniquement par Spring et les tests du même
   * package. */
  NotificationVersionPushService(
      final ConfigServiceWorker configService,
      final NamedParameterJdbcTemplate jdbc,
      final LogsAdminWorker logsAdminWorker,
      final FabriquePushService fabriquePushService,
      final Clock horloge) {
    this.horloge = horloge;
    this.configService = configService;
    this.jdbc = jdbc;
    this.logsAdminWorker = logsAdminWorker;
    this.fabriquePushService = fabriquePushService;
    this.envoi =
        new EnvoiPushAbonnement(
            new SuiviEchecsPush(jdbc, logsAdminWorker), SOURCE_LOGS, () -> {}, () -> {});
  }

  /**
   * Envoie la notification "nouvelle version" aux utilisateurs opt-in
   * ({@code notif_nouvelle_version}) ayant au moins un abonnement push actif et
   * qui n'ont pas déjà reçu cette version.
   * @param version version applicative à annoncer (ex. {@code "3.0.0"})
   * @return le nombre d'abonnements notifiés avec succès
   */
  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public int notifierVersion(final String version) {
    Objects.requireNonNull(version);
    // Rien n'est consigné : le passage de 11 h enverra l'annonce.
    if (PlageSilencieusePush.estActive(horloge.instant())) {
      LOG.info("Plage silencieuse : annonce push de la version reportée");
      return 0;
    }
    final Optional<String> clePublique = configService.lireConfig("VAPID_PUBLIC_KEY");
    final Optional<String> clePrivee = configService.lireConfig("VAPID_PRIVATE_KEY");
    if (clePublique.isEmpty() || clePrivee.isEmpty()) {
      LOG.debug("VAPID non configuré — notification nouvelle version ignorée");
      return 0;
    }

    final List<Map<String, Object>> abonnements = chargerAbonnementsOptIn(version);
    if (abonnements.isEmpty()) {
      return 0;
    }

    final String contactEmail = configService.lireConfig("CONTACT_EMAIL").orElse("");
    final ClientWebPush pushService;
    try {
      pushService =
          fabriquePushService.creer(clePublique.get(), clePrivee.get(), "mailto:" + contactEmail);
    } catch (Exception e) {
      LOG.error("Impossible d'initialiser le service VAPID", e);
      return 0;
    }

    final String baseUrl = configService.lireConfig("PUBLIC_BASE_URL").orElse("");
    final String payload = construirePayload(version, baseUrl);
    final int nbEnvoyes = envoyerAAbonnements(pushService, abonnements, payload, version);

    logsAdminWorker.inserer(
        "info",
        "push",
        "notification nouvelle version envoyée",
        Map.of("version", version, "nbEnvoyes", nbEnvoyes, "nbAbonnements", abonnements.size()));
    return nbEnvoyes;
  }

  // Un utilisateur déjà notifié de cette version, ou dont la fréquence est «
  // Jamais », est écarté.
  private List<Map<String, Object>> chargerAbonnementsOptIn(final String version) {
    return jdbc.queryForList(
        """
        SELECT pa.id, pa.user_id, pa.endpoint, pa.p256dh, pa.auth
        FROM push_abonnements pa
        JOIN user_config uc ON uc.user_id = pa.user_id
        WHERE uc.notif_nouvelle_version = true
          AND uc.frequence_notifications <> 'jamais'
          AND NOT EXISTS (SELECT 1 FROM notifications_version nv
                          WHERE nv.user_id = pa.user_id AND nv.version = :version)
        """,
        Map.of("version", version));
  }

  /* package-private : contrôlé par les tests (même package). */
  static String construirePayload(final String version, final String baseUrl) {
    return """
    {"title":"%s","body":"%s","icon":"%s/images/icon-192.png","url":"/changelog"}\
    """
        .formatted(
            UtilitairesChaine.echapperJson("Strapontin v" + version),
            "Une nouvelle version est disponible. Touchez pour voir ce qui change.",
            baseUrl);
  }

  private int envoyerAAbonnements(
      final ClientWebPush pushService,
      final List<Map<String, Object>> abonnements,
      final String payload,
      final String version) {
    int nbEnvoyes = 0;
    final Set<String> notifies = new LinkedHashSet<>();
    for (final Map<String, Object> ab : abonnements) {
      if (envoi.envoyer(pushService, ab, (String) ab.get("user_id"), payload)) {
        nbEnvoyes++;
        notifies.add((String) ab.get("user_id"));
      }
    }
    // Un seul appareil atteint suffit : l'utilisateur est prévenu, pas de seconde
    // annonce.
    for (final String userId : notifies) {
      jdbc.update(
          "INSERT INTO notifications_version (user_id, version) VALUES (:userId, :version)"
              + " ON CONFLICT DO NOTHING",
          Map.of("userId", userId, "version", version));
    }
    return nbEnvoyes;
  }
}
