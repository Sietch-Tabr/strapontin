/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

/**
 * Compte créé par un admin ; le lien est à transmettre si l'envoi a échoué.
 * @param email email du compte créé
 * @param identifiant identifiant temporaire généré
 * @param lienReset lien d'activation
 * @param emailEnvoye envoi réussi
 * @author Kwaite
 */
public record ResultatCreation(
    String email, String identifiant, String lienReset, boolean emailEnvoye) {}
