import {
    Suspense,
    type ReactNode,
} from "react";

import {
    WorkspaceShell,
} from "@/components/layout/workspace-shell";

import {
    LoadingState,
} from "@/components/ui/loading-state";

import {
    requireAdminSession,
} from "@/lib/auth/session";

async function ProtectedDashboardLayout({
  children,
}: {
  children: ReactNode;
}) {
    await requireAdminSession();

    return (
        <WorkspaceShell>
            {children}
        </WorkspaceShell>
    );
}

export default function DashboardLayout({
  children,
}: {
  children: ReactNode;
}) {
    return (
        <Suspense
            fallback={
                <LoadingState message="Checking access..." />
            }
        >
            <ProtectedDashboardLayout>
                {children}
            </ProtectedDashboardLayout>
        </Suspense>
    );
}