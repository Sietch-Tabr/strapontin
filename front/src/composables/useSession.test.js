import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import { sessionRef, useSession } from "./useSession.js";

const push = vi.fn();
vi.mock("vue-router", () => ({
  useRouter: () => ({ push, replace: vi.fn() }),
  useRoute: () => ({ meta: {}, path: "/" }),
}));

const reponse = (status, corps) =>
  new Response(JSON.stringify(corps), { status });

describe("useSession", () => {
  let fetchOriginal;

  beforeEach(() => {
    fetchOriginal = globalThis.fetch;
    sessionRef.value = null;
    push.mockClear();
  });

  afterEach(() => {
    globalThis.fetch = fetchOriginal;
  });

  it("chargerSession_erreurServeur_nePlacePasLeCorpsEnSession", async () => {
    globalThis.fetch = vi.fn().mockResolvedValue(reponse(500, { erreur: "x" }));

    await useSession().chargerSession();

    expect(sessionRef.value).toBeNull();
    expect(push).not.toHaveBeenCalled();
  });

  it("verifierSessionExpiree_401Confirme_renvoieALaConnexion", async () => {
    sessionRef.value = { username: "a" };
    globalThis.fetch = vi.fn().mockResolvedValue(reponse(401, {}));

    expect(await useSession().verifierSessionExpiree()).toBe(true);
    expect(push).toHaveBeenCalledWith("/login");
  });

  it("verifierSessionExpiree_sessionValide_neRedirigePas", async () => {
    sessionRef.value = { username: "a" };
    globalThis.fetch = vi
      .fn()
      .mockResolvedValue(reponse(200, { username: "a" }));

    expect(await useSession().verifierSessionExpiree()).toBe(false);
    expect(push).not.toHaveBeenCalled();
  });
});
