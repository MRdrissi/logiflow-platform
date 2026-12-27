"use client";

import { useRouter } from "next/navigation";
import { useEffect, useRef, type ReactNode } from "react";

import { X } from "lucide-react";

const SLIDE_MS = 300;

/** Slides in from the right edge, or back out with "reverse". */
function slide(
    panel: HTMLDialogElement,
    direction: "normal" | "reverse"
): Promise<Animation> {
    const reducedMotion = window.matchMedia(
        "(prefers-reduced-motion: reduce)"
    ).matches;

    return panel.animate(
        { translate: ["100%", "0"] },
        {
            duration: reducedMotion ? 0 : SLIDE_MS,
            easing: "ease-out",
            direction,
            fill: "both",
        }
    ).finished;
}

/** Side panel over the list. The URL decides whether it is open. */
export function SidePanel({
  label,
  closeHref,
  children,
}: {
  label: string;
  closeHref: string;
  children: ReactNode;
}) {
    const router = useRouter();
    const dialog = useRef<HTMLDialogElement>(null);
    const closing = useRef(false);

    useEffect(() => {
        const element = dialog.current;

        if (element && !element.open) {
            element.showModal();

            // A finished animation would still move the notices, which are
            // placed from the edges of the screen.
            void slide(element, "normal")
                .then(animation => animation.cancel());
        }

        // A hidden page must not keep a window open.
        return () => element?.close();
    }, []);

    async function close() {
        const element = dialog.current;

        if (!element || closing.current) {
            return;
        }

        closing.current = true;

        // The new URL removes the panel: let it slide out first.
        await slide(element, "reverse");
        element.close();

        // Replace: going back must not open the panel again.
        router.replace(closeHref, { scroll: false });
    }

    return (
        <dialog
            ref={dialog}
            aria-label={label}
            onCancel={(event) => {
                event.preventDefault();
                close();
            }}
            onClick={(event) => {
                // The content covers the panel: this is the backdrop.
                if (event.target === event.currentTarget) {
                    close();
                }
            }}
            className="my-0 ml-auto mr-0 h-dvh max-h-none w-full max-w-xl
                       rounded-l-[20px] bg-background text-foreground
                       shadow-[-8px_0_32px_rgb(0_0_0/0.35)]
                       backdrop:bg-foreground/50"
        >
            <div className="min-h-full">
                {/* Stays above the content, without taking any space. */}
                <div className="sticky top-0 z-10 h-0">
                    <button
                        type="button"
                        onClick={close}
                        className="absolute right-4 top-3 flex size-10
                                   items-center justify-center
                                   rounded-full text-muted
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
            </div>
        </dialog>
    );
}
