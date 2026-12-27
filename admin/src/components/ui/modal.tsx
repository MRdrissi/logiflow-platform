import type { ReactNode, Ref } from "react";

import { X } from "lucide-react";

/** A centered window with a title and a close button. */
export function Modal({
  ref,
  titleId,
  title,
  wide = false,
  onClose,
  onCancel,
  onClosed,
  children,
}: {
  ref: Ref<HTMLDialogElement>;
  titleId: string;
  title: string;
  wide?: boolean;
  /** Called by the close button. */
  onClose: () => void;
  /** Called by the Escape key, before the window closes. */
  onCancel?: (event: { preventDefault: () => void }) => void;
  onClosed?: () => void;
  children: ReactNode;
}) {
    return (
        <dialog
            ref={ref}
            aria-labelledby={titleId}
            onCancel={onCancel}
            onClose={onClosed}
            className={`m-auto w-[calc(100%-32px)]
                        rounded-xl border border-border
                        bg-surface p-6 text-foreground
                        backdrop:bg-foreground/50
                        ${wide ? "max-w-2xl" : "max-w-lg"}`}
        >
            <div className="flex items-center justify-between">
                <h2 id={titleId} className="section-title">
                    {title}
                </h2>

                <button
                    type="button"
                    onClick={onClose}
                    className="flex size-10 items-center
                               justify-center rounded-full
                               text-muted
                               hover:bg-primary-container"
                >
                    <X
                        size={24}
                        strokeWidth={2}
                        aria-hidden="true"
                    />

                    <span className="sr-only">Close</span>
                </button>
            </div>

            {children}
        </dialog>
    );
}
