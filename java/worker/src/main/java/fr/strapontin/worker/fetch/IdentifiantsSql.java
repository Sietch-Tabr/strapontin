/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.fetch;

import java.util.List;
import java.util.UUID;

/**
 * Identifiants passés en paramètre de requête.
 *
 * @since 3.2.7
 * @author Kwaite
 */
final class IdentifiantsSql {

  private IdentifiantsSql() {}

  // Liste d'uuid : un transtypage de la colonne en texte écarterait son index.
  /* package-private : appelé par WorkerFetchCommun. */
  static List<?> enUuid(final List<String> ids) {
    return ids.stream().map(UUID::fromString).toList();
  }
}
