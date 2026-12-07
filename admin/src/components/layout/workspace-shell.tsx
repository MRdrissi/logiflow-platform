import type { ReactNode } from "react";

import { Header } from "@/components/layout/header";
import { Navigation } from "@/components/layout/navigation";

export function WorkspaceShell({
  children,
}: {
  children: ReactNode;
}) {
    return (
        <div className="flex min-h-dvh flex-col">

            <Header />

            <main className="mx-auto w-full flex-1
                             max-w-[var(--workspace-width)]
                             p-6">
                {children}
            </main>

            <div className="sticky bottom-0">
                <Navigation />
            </div>

        </div>
    );
}