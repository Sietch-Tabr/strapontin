package fr.strapontin.worker.persister;

import fr.strapontin.worker.persister.PersisterConcerts.ResultatPersistance;

/**
 * Levée quand au moins une fiche d'un lot n'a pas pu être persistée, une fois toutes les autres
 * écrites. Porte le bilan des fiches réellement écrites pour que le compteur du job reste exact.
 */
public class PersistanceIncompleteException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final transient ResultatPersistance resultatPartiel;
  private final int nombreFichesEnEchec;

  /**
   * @param resultatPartiel bilan des fiches écrites malgré l'échec
   * @param nombreFichesEnEchec nombre de fiches non persistées
   * @param message description de l'échec, avec la cause de la première fiche en échec
   * @param cause exception de la première fiche en échec
   */
  public PersistanceIncompleteException(
      final ResultatPersistance resultatPartiel,
      final int nombreFichesEnEchec,
      final String message,
      final Throwable cause) {
    super(message, cause);
    this.resultatPartiel = resultatPartiel;
    this.nombreFichesEnEchec = nombreFichesEnEchec;
  }

  /**
   * @return bilan des fiches réellement écrites
   */
  public ResultatPersistance resultatPartiel() {
    return resultatPartiel;
  }

  /**
   * @return nombre de fiches non persistées
   */
  public int nombreFichesEnEchec() {
    return nombreFichesEnEchec;
  }
}
