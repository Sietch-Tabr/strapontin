import { describe, it, expect, vi } from "vitest";
import { focaliserContenu } from "./focusContenu.js";

function document_(focusDansLeContenu) {
  const contenu = {
    focus: vi.fn(),
    contains: () => focusDansLeContenu,
  };
  return { contenu, activeElement: {}, getElementById: () => contenu };
}

describe("focaliserContenu", () => {
  it("focaliserContenu_focusHorsDuContenu_leRamène", () => {
    const doc = document_(false);

    focaliserContenu(doc);

    expect(doc.contenu.focus).toHaveBeenCalledOnce();
  });

  it("focaliserContenu_champDéjàChoisiParLaPage_leLaisse", () => {
    const doc = document_(true);

    focaliserContenu(doc);

    expect(doc.contenu.focus).not.toHaveBeenCalled();
  });
});
