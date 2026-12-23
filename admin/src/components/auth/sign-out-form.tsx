import type { ReactNode } from "react";

export function SignOutForm({
  className,
  children,
}: {
  className: string;
  children: ReactNode;
}) {
    return (
        <form action="/api/auth/logout" method="post">
            <button type="submit" className={className}>
                {children}
            </button>
        </form>
    );
}
