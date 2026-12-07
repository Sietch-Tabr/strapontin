/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Horloge figée à midi du jour du lancement, partagée par les tests Eventim :
 * un test à cheval sur minuit reste stable.
 *
 * @since 3.2.4
 * @author Kwaite
 */
final class HorlogeDeTest {

  static final Clock HORLOGE =
      Clock.fixed(
          LocalDate.now().atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant(),
          ZoneId.systemDefault());
  static final LocalDate AUJOURD_HUI = LocalDate.now(HORLOGE);

  private HorlogeDeTest() {}
}
