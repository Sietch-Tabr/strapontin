package fr.strapontin.worker.persister;

import fr.strapontin.worker.persister.PersisterConcerts.ResultatPersistance;

/**
 * Levée quand une fiche d'un lot n'a pas pu être persistée, les autres étant
 * écrites. Porte le bilan des fiches écrites pour un compteur de job exact.
 */
public class PersistanceIncompleteException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final transient ResultatPersistance bilanPartiel;
  private final int fichesEnEchec;

  /**
   * @param resultatPartiel bilan des fiches écrites malgré l'échec
   * @param nombreFichesEnEchec nombre de fiches non persistées
   * @param message description de l'échec
   * @param cause exception de la première fiche en échec
   */
  public PersistanceIncompleteException(
      final ResultatPersistance resultatPartiel,
      final int nombreFichesEnEchec,
      final String message,
      final Throwable cause) {
    super(message, cause);
    this.bilanPartiel = resultatPartiel;
    this.fichesEnEchec = nombreFichesEnEchec;
  }

  /**
   * @return bilan des fiches réellement écrites
   */
  public ResultatPersistance resultatPartiel() {
    return bilanPartiel;
  }

  /**
   * @return nombre de fiches non persistées
   */
  public int nombreFichesEnEchec() {
    return fichesEnEchec;
  }
}
