import { describe, expect, it } from "vitest";
import { attributSecure, urlHttp } from "./liens.js";

describe("urlHttp", () => {
  it("garde une adresse http ou https", () => {
    expect(urlHttp("https://billets.exemple.fr/a?b=1")).toBe(
      "https://billets.exemple.fr/a?b=1",
    );
    expect(urlHttp("http://exemple.fr")).toBe("http://exemple.fr");
  });

  it("refuse les autres schémas et les valeurs inutilisables", () => {
    expect(urlHttp("javascript:alert(1)")).toBe("");
    expect(urlHttp("data:text/html,<b>x</b>")).toBe("");
    expect(urlHttp("//exemple.fr")).toBe("");
    expect(urlHttp("")).toBe("");
    expect(urlHttp(null)).toBe("");
    expect(urlHttp(42)).toBe("");
  });
});

describe("attributSecure", () => {
  it("n'est posé qu'en HTTPS", () => {
    expect(attributSecure("https:")).toBe("; Secure");
    expect(attributSecure("http:")).toBe("");
  });
});
