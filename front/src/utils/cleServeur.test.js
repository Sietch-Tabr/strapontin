import { describe, expect, it } from "vitest";
import { memeCle } from "./cleServeur.js";

describe("memeCle", () => {
  const attendue = new Uint8Array([4, 1, 2]);

  it("reconnaît la même clé", () => {
    expect(memeCle(new Uint8Array([4, 1, 2]).buffer, attendue)).toBe(true);
  });

  it("refuse une clé régénérée ou absente", () => {
    expect(memeCle(new Uint8Array([4, 1, 3]).buffer, attendue)).toBe(false);
    expect(memeCle(new Uint8Array([4, 1]).buffer, attendue)).toBe(false);
    expect(memeCle(null, attendue)).toBe(false);
  });
});
