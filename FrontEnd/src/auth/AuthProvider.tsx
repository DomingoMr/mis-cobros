import { useEffect, useState, useSyncExternalStore, type ReactNode } from "react";
import { authenticationConfiguration, type AuthConfiguration } from "./config";
import { AuthenticationRuntime } from "./runtime";
import { AuthenticationContext } from "./context";

export function AuthProvider({ children, configuration }: { children: ReactNode; configuration?: AuthConfiguration }) {
  const [runtime] = useState(() => new AuthenticationRuntime(configuration ?? authenticationConfiguration()));
  const state = useSyncExternalStore(runtime.subscribe, runtime.getSnapshot, runtime.getSnapshot);
  useEffect(() => {
    const detach = runtime.attach();
    void runtime.initialize();
    return detach;
  }, [runtime]);
  return <AuthenticationContext.Provider value={{ runtime, state }}>{children}</AuthenticationContext.Provider>;
}
