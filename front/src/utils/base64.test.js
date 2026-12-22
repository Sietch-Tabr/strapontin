import { describe, it, expect } from "vitest";
import { enBase64 } from "./base64.js";

describe("enBase64", () => {
  it("enBase64_octetsQuelconques_rendLeBase64Standard", () => {
    const octets = new Uint8Array([0, 251, 255, 16]);

    expect(enBase64(octets.buffer)).toBe("APv/EA==");
  });
});
