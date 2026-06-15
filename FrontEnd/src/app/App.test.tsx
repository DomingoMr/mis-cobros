import "@testing-library/jest-dom/vitest";
import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it } from "vitest";
import { App } from "./App";

describe("App", () => {
  beforeEach(() => {
    window.history.pushState({}, "", "/");
  });

  it("renders the debt claims home page", () => {
    render(<App />);

    expect(screen.getByRole("heading", { name: /reclamaciones de deuda/i })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /crear nueva reclamación/i })).toBeInTheDocument();
  });

  it("renders the claim detail route placeholder", () => {
    window.history.pushState({}, "", "/reclamaciones/claim-123");

    render(<App />);

    expect(screen.getByRole("heading", { name: /detalle de reclamación/i })).toBeInTheDocument();
    expect(screen.getByText("claim-123")).toBeInTheDocument();
  });
});
