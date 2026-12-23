package fr.strapontin.worker.persister;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/**
 * Enchaînement nocturne des fusions : chacune est appelée, dans l'ordre, et comptée.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class FusionsNocturnesTest {

  @Test
  void fusionnerFichesPerimeesEtSeances_chaqueFusionAppeleeDansLOrdre_additionneLesResultats() {
    final FusionEvenementsArtisteService artiste = mock(FusionEvenementsArtisteService.class);
    final FusionProduitsEventimService produit = mock(FusionProduitsEventimService.class);
    final FusionSeancesDeuxSourcesService seance = mock(FusionSeancesDeuxSourcesService.class);
    // Puissances de deux : la somme dit quelle fusion manque.
    when(produit.retirerObservationsDeProduitReattribue()).thenReturn(1);
    when(produit.fusionner()).thenReturn(2);
    when(produit.fusionnerProduitsRepublies()).thenReturn(4);
    when(produit.fusionnerProduitsRepubliesAilleurs()).thenReturn(8);
    when(produit.fusionnerRepublicationsAutreIdentifiant()).thenReturn(16);
    when(artiste.fusionnerFichesPerimees()).thenReturn(32);
    when(artiste.fusionnerSeancesHeureChangee()).thenReturn(64);
    when(artiste.fusionnerMemeSeanceDeuxSourcesHeuresProches()).thenReturn(128);
    when(seance.fusionnerSeancesSansHeure()).thenReturn(256);
    when(artiste.fusionnerConcertsDeplaces()).thenReturn(512);

    final int total =
        new FusionsNocturnes(artiste, produit, seance).fusionnerFichesPerimeesEtSeances();

    assertEquals(1023, total);
    final InOrder ordre = inOrder(produit, artiste, seance);
    ordre.verify(produit).retirerObservationsDeProduitReattribue();
    ordre.verify(produit).fusionner();
    ordre.verify(produit).fusionnerProduitsRepublies();
    ordre.verify(produit).fusionnerProduitsRepubliesAilleurs();
    ordre.verify(produit).fusionnerRepublicationsAutreIdentifiant();
    ordre.verify(artiste).fusionnerFichesPerimees();
    ordre.verify(artiste).fusionnerSeancesHeureChangee();
    ordre.verify(artiste).fusionnerMemeSeanceDeuxSourcesHeuresProches();
    ordre.verify(seance).fusionnerSeancesSansHeure();
    ordre.verify(artiste).fusionnerConcertsDeplaces();
  }
}
