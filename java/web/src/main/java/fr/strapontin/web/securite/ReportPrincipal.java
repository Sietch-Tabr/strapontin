package fr.strapontin.web.securite;

import jakarta.servlet.http.HttpSession;
import java.util.Objects;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;

/**
 * Report d'un compte modifié (identifiant, adresse) sur ses sessions : un
 * contexte figé garderait l'ancienne valeur.
 *
 * @since 3.2.8
 * @author Kwaite
 */
public final class ReportPrincipal {

  private ReportPrincipal() {}

  /**
   * Ferme les autres sessions du compte et reconstruit le contexte de la
   * session courante.
   *
   * @param sessions sessions enregistrées
   * @param actualise principal portant les valeurs à jour
   * @param courante session de la requête, {@code null} s'il n'y en a pas
   */
  public static void reporter(
      final FindByIndexNameSessionRepository<? extends Session> sessions,
      final UtilisateurDetails actualise,
      final HttpSession courante) {
    Objects.requireNonNull(sessions);
    Objects.requireNonNull(actualise);
    final String idCourant = courante == null ? null : courante.getId();
    sessions.findByPrincipalName(actualise.identifiant()).keySet().stream()
        .filter(id -> !id.equals(idCourant))
        .forEach(sessions::deleteById);
    if (courante == null) {
      return;
    }
    final SecurityContext contexte = SecurityContextHolder.createEmptyContext();
    contexte.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            actualise, null, actualise.getAuthorities()));
    SecurityContextHolder.setContext(contexte);
    courante.setAttribute(
        HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, contexte);
  }
}
