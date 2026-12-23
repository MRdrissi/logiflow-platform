import type { ReactNode } from "react";

export function AuthLayout({
  children,
}: {
  children: ReactNode;
}) {
    return (
        <main className="flex min-h-dvh items-center justify-center p-6">
            <div className="w-full max-w-[var(--auth-width)]">
                {children}
            </div>
        </main>
    );
}