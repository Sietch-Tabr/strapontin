/// Base64 d'un tampon, sans `Uint8Array.toBase64`, absent des navigateurs un peu anciens.
export function enBase64(tampon) {
  return btoa(String.fromCharCode(...new Uint8Array(tampon)));
}
