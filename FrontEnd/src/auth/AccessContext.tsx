import { createContext, useContext } from "react";

export type AccessPermissions = {
  canRead: boolean;
  canWrite: boolean;
  manualNotificationsEnabled: boolean;
};

export const AccessContext = createContext<AccessPermissions>({
  canRead: false,
  canWrite: false,
  manualNotificationsEnabled: false,
});

export function useAccessPermissions() {
  return useContext(AccessContext);
}
