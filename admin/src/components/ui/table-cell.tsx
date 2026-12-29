import type { ReactNode } from "react";

/** Shows its own label on small screens, where the header is hidden. */
export function TableCell({
  label,
  children,
}: {
  label: string;
  children: ReactNode;
}) {
    return (
        <td className="wrap-anywhere lg:px-3 lg:py-4 xl:px-4">
            <span
                className="mb-1 block text-xs text-muted lg:hidden"
            >
                {label}
            </span>

            {children}
        </td>
    );
}
