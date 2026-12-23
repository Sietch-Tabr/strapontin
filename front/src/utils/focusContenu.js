// Une page qui a placé le focus sur son champ au montage le garde.
export function focaliserContenu(doc) {
  const contenu = doc.getElementById("contenu-principal");
  if (contenu && !contenu.contains(doc.activeElement)) {
    contenu.focus({ preventScroll: true });
  }
}
