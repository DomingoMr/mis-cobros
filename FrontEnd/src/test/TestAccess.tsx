import type { ReactNode } from "react";
import { AccessContext, type AccessPermissions } from "../auth/AccessContext";

const fullTestAccess: AccessPermissions = { canRead: true, canWrite: true, manualNotificationsEnabled: true };

export function TestAccess({ children, permissions = fullTestAccess }: { children: ReactNode; permissions?: AccessPermissions }) {
  return <AccessContext.Provider value={permissions}>{children}</AccessContext.Provider>;
}
