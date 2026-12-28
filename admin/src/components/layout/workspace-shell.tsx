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
                             has-[[data-full-width]]:max-w-none
                             lg:has-[[data-full-width]]:px-16
                             p-6">
                {children}
            </main>

            <div className="sticky bottom-0">
                <Navigation />
            </div>

        </div>
    );
}