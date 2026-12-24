/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** Vérifie que la prod ne fait confiance à X-Forwarded-For que du proxy inverse. */
class ProxysDeConfianceProdTest {

  private static String motif;
  private static Pattern proxys;

  @BeforeAll
  static void charger() throws IOException {
    final Properties proprietes = new Properties();
    try (InputStream flux =
        ProxysDeConfianceProdTest.class.getResourceAsStream("/application-prod.properties")) {
      assertNotNull(flux);
      proprietes.load(flux);
    }
    motif = proprietes.getProperty("server.tomcat.remoteip.internal-proxies");
    proxys = compiler(new MockEnvironment());
  }

  private static Pattern compiler(final MockEnvironment environnement) {
    return Pattern.compile(environnement.resolveRequiredPlaceholders(motif));
  }

  @Test
  void proxysDeConfiance_adresseIpv6Renseignee_accepteeSeule() {
    final Pattern avecIpv6 =
        compiler(
            new MockEnvironment().withProperty("PROXY_INVERSE_IPV6", "2001:db8:0:20:0:0:0:98"));

    assertTrue(avecIpv6.matcher("2001:db8:0:20:0:0:0:98").matches());
    assertTrue(avecIpv6.matcher("192.168.20.98").matches());
    assertFalse(avecIpv6.matcher("2001:db8:0:20:0:0:0:99").matches());
    assertFalse(proxys.matcher("2001:db8:0:20:0:0:0:98").matches());
  }

  @Test
  void proxysDeConfiance_proxyInverseEtBoucleLocale_acceptes() {
    assertTrue(proxys.matcher("192.168.20.98").matches());
    assertTrue(proxys.matcher("127.0.0.1").matches());
    assertTrue(proxys.matcher("0:0:0:0:0:0:0:1").matches());
  }

  @Test
  void proxysDeConfiance_autrePosteDuReseauLocal_refuse() {
    assertFalse(proxys.matcher("192.168.20.5").matches());
    assertFalse(proxys.matcher("192.168.10.98").matches());
    assertFalse(proxys.matcher("192.168.20.980").matches());
    assertFalse(proxys.matcher("10.0.0.1").matches());
  }
}
