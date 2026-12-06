/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.util.List;

// Concert brut, ses formes normalisées et les observations déjà absorbées, le
// temps du dédoublonnage.
record ConcertEnrichi(
    ConcertBrut concert,
    String artisteNorm,
    String villeNorm,
    String salleNorm,
    List<ObservationFusionnee> observationsAbsorbees) {}
