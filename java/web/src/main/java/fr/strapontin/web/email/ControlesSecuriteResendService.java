/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import com.resend.Resend;
import com.resend.core.exception.ResendException;
import com.resend.services.securitychecks.model.SecurityCheck;
import com.resend.services.securitychecks.model.SecurityCheckFinding;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.config.ConfigService;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Contrôles de sécurité du compte Resend : clés inutilisées ou trop larges,
 * bibliothèque en retard, double authentification de l'équipe.
 * @since 3.2.9
 * @author Kwaite
 */
@Service
// Le SDK enveloppe un délai dépassé en RuntimeException.
@SuppressWarnings("PMD.AvoidCatchingGenericException")
public class ControlesSecuriteResendService {

  private static final Logger LOG = LoggerFactory.getLogger(ControlesSecuriteResendService.class);

  private final ConfigService configService;
  private final Function<String, Resend> fabriqueResend;

  /**
   * @param configService lecture de la clé API Resend
   */
  @Autowired
  public ControlesSecuriteResendService(final ConfigService configService) {
    this(configService, Resend::new);
  }

  /* package-private : injection de test (fabrique Resend personnalisée). */
  ControlesSecuriteResendService(
      final ConfigService configService, final Function<String, Resend> fabriqueResend) {
    this.configService = configService;
    this.fabriqueResend = fabriqueResend;
  }

  /**
   * Un contrôle et son dernier résultat.
   * @param id identifiant du contrôle (ex. {@code api_keys.least_privilege})
   * @param statut {@code passed}, {@code failed} ou {@code unknown}
   * @param constats nombre d'éléments en cause
   * @param lien page du tableau de bord Resend, ou {@code null}
   * @param verifieLe dernière exécution (format ISO), ou {@code null}
   */
  public record ControleSecurite(
      String id, String statut, int constats, String lien, String verifieLe) {}

  /** Appel au SDK, dont chaque méthode déclare la même exception. */
  @FunctionalInterface
  private interface Appel<T> {
    T executer(Resend client) throws ResendException;
  }

  /**
   * @return les contrôles du compte
   * @throws ErreurMetier si Resend n'est pas configuré ou ne répond pas
   */
  public List<ControleSecurite> lister() {
    return appeler(client -> client.securityChecks().list().getData()).stream()
        .map(ControlesSecuriteResendService::versControle)
        .toList();
  }

  /**
   * @param id identifiant du contrôle
   * @return noms des clés, applications ou versions en cause
   * @throws ErreurMetier si Resend n'est pas configuré ou ne répond pas
   */
  public List<String> listerConstats(final String id) {
    Objects.requireNonNull(id);
    return appeler(client -> client.securityChecks().listFindings(id).getData()).stream()
        .map(ControlesSecuriteResendService::decrire)
        .toList();
  }

  /**
   * Demande une nouvelle exécution ; ses résultats arrivent en quelques minutes.
   * @throws ErreurMetier si Resend n'est pas configuré ou refuse la demande
   */
  public void relancer() {
    appeler(client -> client.securityChecks().recheck());
  }

  private <T> T appeler(final Appel<T> appel) {
    final String cle =
        configService
            .lireConfig("RESEND_API_KEY")
            .orElseThrow(() -> new ErreurMetier("Clé Resend absente."));
    try {
      return Objects.requireNonNull(appel.executer(fabriqueResend.apply(cle)));
    } catch (ResendException | RuntimeException e) {
      LOG.warn("Contrôles de sécurité Resend indisponibles : {}", e.getMessage());
      final ErreurMetier erreur =
          new ErreurMetier(
              "Resend n'a pas répondu, ou la clé n'a pas l'accès complet qu'il exige.", 502);
      erreur.initCause(e);
      throw erreur;
    }
  }

  private static ControleSecurite versControle(final SecurityCheck controle) {
    final Integer constats = controle.getFindingCount();
    return new ControleSecurite(
        controle.getId(),
        controle.getStatus(),
        constats != null ? constats : 0,
        controle.getDashboardUrl(),
        controle.getUpdatedAt());
  }

  private static String decrire(final SecurityCheckFinding constat) {
    return constat.getLatestVersion() != null
        ? constat.getName() + " (dernière version : " + constat.getLatestVersion() + ")"
        : constat.getName();
  }
}
