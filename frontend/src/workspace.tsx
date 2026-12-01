import { createContext, useContext, useMemo, type ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { accountApi, api, createWorkspaceApi, type Household } from "./api";

type Workspace = {
  mode: "demo" | "household";
  root: "/app" | "/home";
  key: readonly string[];
  householdId: string | null;
  role: Household["role"] | null;
  api: ReturnType<typeof createWorkspaceApi>;
};

const WorkspaceContext = createContext<Workspace>({ mode: "demo", root: "/app", key: ["demo"], householdId: null, role: null, api });

export function HouseholdWorkspace({ accountId, householdId, role, children }: {
  accountId: string;
  householdId: string;
  role: Household["role"];
  children: ReactNode;
}) {
  const value = useMemo<Workspace>(() => ({
    mode: "household",
    root: "/home",
    key: ["household", accountId, householdId],
    householdId,
    role,
    api: createWorkspaceApi(householdId)
  }), [accountId, householdId, role]);
  return <WorkspaceContext.Provider value={value}>{children}</WorkspaceContext.Provider>;
}

export const useWorkspace = () => useContext(WorkspaceContext);

export function useWorkspacePreferences() {
  const { key, mode } = useWorkspace();
  return useQuery({ queryKey: [...key, "preferences"], queryFn: accountApi.preferences, enabled: mode === "household" });
}
