import { describe, expect, it } from "vitest";
import { pageVidee } from "./pageVidee.js";

describe("pageVidee", () => {
  it("renvoie à la dernière page existante", () => {
    expect(pageVidee(0, 1, 1)).toBe(0);
    expect(pageVidee(0, 2, 0)).toBe(0);
  });

  it("ne relit rien quand la page a des éléments ou est la première", () => {
    expect(pageVidee(3, 1, 2)).toBeNull();
    expect(pageVidee(0, 0, 0)).toBeNull();
  });
});
