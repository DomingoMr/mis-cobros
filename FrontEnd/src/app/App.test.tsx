import "@testing-library/jest-dom/vitest";
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { App } from "./App";

describe("App", () => {
  it("renders the debt claims home page", () => {
    render(<App />);

    expect(screen.getByRole("heading", { name: /reclamaciones de deuda/i })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /crear nueva reclamación/i })).toBeInTheDocument();
  });
});

