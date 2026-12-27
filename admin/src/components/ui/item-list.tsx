import type { ReactNode } from "react";

/** Labelled values in two columns, for the sections of a side panel. */
export function ItemList({ children }: { children: ReactNode }) {
    return (
        <dl className="grid grid-cols-2 gap-4 text-sm">
            {children}
        </dl>
    );
}

export function Item({
  label,
  wide = false,
  children,
}: {
  label: string;
  /** Uses the full width of the section. */
  wide?: boolean;
  children: ReactNode;
}) {
    return (
        <div className={wide ? "col-span-2" : undefined}>
            <dt className="text-xs text-muted">{label}</dt>
            <dd className="mt-1 wrap-anywhere">{children}</dd>
        </div>
    );
}
