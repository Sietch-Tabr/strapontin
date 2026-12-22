import { onActivated } from "vue";

/// Recharge un onglet gardé par KeepAlive quand on y revient ; le premier affichage est déjà
/// chargé par `onMounted`.
export function useRafraichirAuRetour(charger) {
  let dejaAffiche = false;
  onActivated(() => {
    if (dejaAffiche) charger();
    dejaAffiche = true;
  });
}
