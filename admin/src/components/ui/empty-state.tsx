import Link from "next/link";

import type { LucideIcon } from "lucide-react";

export function EmptyState({
  icon: Icon,
  message,
  firstPageHref,
}: {
  icon: LucideIcon;
  message: string;
  /** Set when the requested page is after the last one. */
  firstPageHref?: string;
}) {
    return (
        <div className="mt-12 flex flex-col
                        items-center text-center">

            <Icon
                size={64}
                strokeWidth={2}
                className="text-primary"
                aria-hidden="true"
            />

            <p className="mt-4 text-muted">
                {message}
            </p>

            {firstPageHref && (
                <Link
                    href={firstPageHref}
                    className="outlined-button mt-6"
                >
                    Go to first page
                </Link>
            )}
        </div>
    );
}
