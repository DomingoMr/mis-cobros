import { describe, expect, it } from "vitest";
import { safeExternalUrl } from "./safeExternalUrl";

describe("external evidence links", () => {
  it.each(["javascript:alert(1)", "data:text/html,test", "file:///etc/passwd", "/relative", "//evil.example", "http://public.example/tx/one", "https://user:password@example.com/tx/one"])(
    "rejects an unsafe or ambiguous URL: %s", (url) => expect(safeExternalUrl(url)).toBeUndefined(),
  );
  it("preserves secure block explorer links", () => {
    expect(safeExternalUrl("https://polygonscan.com/tx/0x123")).toBe("https://polygonscan.com/tx/0x123");
  });
  it("allows local HTTP explorers without allowing a lookalike hostname", () => {
    expect(safeExternalUrl("http://127.0.0.1:4000/tx/one")).toBe("http://127.0.0.1:4000/tx/one");
    expect(safeExternalUrl("http://localhost.evil.example/tx/one")).toBeUndefined();
  });
});
