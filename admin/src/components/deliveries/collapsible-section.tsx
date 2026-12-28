import type { ReactNode } from "react";

import { ChevronDown, type LucideIcon } from "lucide-react";

/**
 * A card with its key information on one line, and the details inside.
 * The browser opens and closes it, without JavaScript.
 */
export function CollapsibleSection({
  title,
  icon: Icon,
  summary,
  defaultOpen = false,
  children,
}: {
  title: string;
  icon: LucideIcon;
  /** Shown while the card is closed. */
  summary?: string;
  defaultOpen?: boolean;
  children: ReactNode;
}) {
    return (
        <details
            open={defaultOpen}
            className="group rounded-xl border border-border
                       bg-surface"
        >
            <summary
                className="flex cursor-pointer list-none
                           items-center gap-4 rounded-xl p-4
                           hover:bg-primary-container/70
                           group-open:rounded-b-none
                           [&::-webkit-details-marker]:hidden"
            >
                <Icon
                    size={20}
                    strokeWidth={2}
                    aria-hidden="true"
                    className="shrink-0 text-primary"
                />

                <div className="min-w-0 flex-1">
                    <h3 className="font-semibold text-primary">
                        {title}
                    </h3>

                    {summary && (
                        <p
                            className="mt-1 text-sm text-muted
                                       group-open:hidden"
                        >
                            {summary}
                        </p>
                    )}
                </div>

                <ChevronDown
                    size={20}
                    strokeWidth={2}
                    aria-hidden="true"
                    className="shrink-0 text-primary
                               transition-transform duration-200
                               group-open:rotate-180
                               motion-reduce:transition-none"
                />
            </summary>

            <div className="border-t border-border p-4">
                {children}
            </div>
        </details>
    );
}
