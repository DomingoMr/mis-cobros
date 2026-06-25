import "@testing-library/jest-dom/vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { App } from "./App";

describe("App", () => {
  afterEach(() => {
    cleanup();
  });

  beforeEach(() => {
    window.history.pushState({}, "", "/");
  });

  it("renders the case files home page", () => {
    render(<App />);

    expect(screen.getByRole("heading", { name: /expedientes y notificaciones/i })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /nuevo expediente/i })).toBeInTheDocument();
  });

  it("renders the case file detail route placeholder", () => {
    window.history.pushState({}, "", "/expedientes/case-file-123");

    render(<App />);

    expect(screen.getByText(/cargando expediente/i)).toBeInTheDocument();
  });
});
