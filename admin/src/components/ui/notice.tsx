"use client";

import {
    createContext,
    useContext,
    useEffect,
    useState,
    type ReactNode,
} from "react";

import { CircleAlert, CircleCheck, X } from "lucide-react";

const SUCCESS_NOTICE_MS = 3000;

export type Notice = { success: boolean; text: string };

type ShowNotice = (notice: Notice | null) => void;

const NoticeContext = createContext<ShowNotice>(() => {});

/** Returns the function that shows a notice, or hides it with null. */
export function useShowNotice(): ShowNotice {
    return useContext(NoticeContext);
}

/** Shows the notices of its children, even after they disappear. */
export function NoticeProvider({ children }: { children: ReactNode }) {
    const [notice, setNotice] = useState<Notice | null>(null);

    // A problem stays visible until the administrator closes it.
    useEffect(() => {
        if (!notice?.success) {
            return;
        }

        const timer = window.setTimeout(
            () => setNotice(null),
            SUCCESS_NOTICE_MS
        );

        return () => window.clearTimeout(timer);
    }, [notice]);

    return (
        <NoticeContext value={setNotice}>
            {children}

            {notice && (
                <NoticeMessage
                    notice={notice}
                    onDismiss={() => setNotice(null)}
                />
            )}
        </NoticeContext>
    );
}

function NoticeMessage({
  notice: { success, text },
  onDismiss,
}: {
  notice: Notice;
  onDismiss: () => void;
}) {
    const Icon = success ? CircleCheck : CircleAlert;

    return (
        <div
            role={success ? "status" : "alert"}
            // On small screens, stay above the navigation bar.
            className={`fixed bottom-24 right-4 z-20 flex max-w-md
                        items-center gap-3 rounded-xl py-3 pl-4 pr-3
                        text-sm text-white shadow-lg
                        max-sm:left-4 lg:bottom-4
                        ${success ? "bg-success" : "bg-warning"}`}
        >
            <Icon
                size={20}
                strokeWidth={2}
                className="shrink-0"
                aria-hidden="true"
            />

            <p className="flex-1 wrap-anywhere">{text}</p>

            <button
                type="button"
                onClick={onDismiss}
                className="flex size-8 shrink-0 items-center
                           justify-center rounded-full
                           hover:bg-white/20"
            >
                <X size={18} strokeWidth={2} aria-hidden="true" />

                <span className="sr-only">Dismiss</span>
            </button>
        </div>
    );
}
