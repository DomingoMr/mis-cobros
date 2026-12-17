import { createContext, useContext } from "react";
import type { AuthenticationRuntime } from "./runtime";

export const AuthenticationContext = createContext<{
  runtime: AuthenticationRuntime;
  state: ReturnType<AuthenticationRuntime["getSnapshot"]>;
} | null>(null);

export function useAuthentication() {
  const context = useContext(AuthenticationContext);
  if (!context) throw new Error("Authentication provider is missing");
  return context;
}
