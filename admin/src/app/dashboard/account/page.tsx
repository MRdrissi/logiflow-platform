import { Suspense } from "react";

import {
    UserRound,
    ShieldCheck,
    Clock,
} from "lucide-react";

import {
    getCurrentSession,
} from "@/lib/auth/session";

import {
    isAccessTokenUsable,
} from "@/lib/auth/session-store";

import {
    LoadingState,
} from "@/components/ui/loading-state";

async function AccountContent() {
    const session = await getCurrentSession();

    const active =
        session !== null &&
        isAccessTokenUsable(session);

    return (
        <section>
            <h1 className="page-title">
                Your account
            </h1>

            <div className="surface-card mt-6">

                <div className="flex items-center gap-4">

                    <UserRound
                        size={24}
                        strokeWidth={2}
                        className="text-primary"
                        aria-hidden="true"
                    />

                    <div>
                        <p className="font-medium">
                            Username
                        </p>

                        <p className="text-sm text-muted">
                            {session?.username ?? "Not signed in"}
                        </p>
                    </div>

                </div>

                <hr className="my-4 border-border" />

                <div className="flex items-center gap-4">

                    <ShieldCheck
                        size={24}
                        strokeWidth={2}
                        className="text-primary"
                        aria-hidden="true"
                    />

                    <div>
                        <p className="font-medium">
                            Authentication
                        </p>

                        <p className={`text-sm ${
                            active
                                ? "text-success"
                                : "text-muted"
                        }`}>
                            {active
                                ? "Session active"
                                : session
                                    ? "Access token expired"
                                    : "Not authenticated"}
                        </p>
                    </div>

                </div>

                <hr className="my-4 border-border" />

                <div className="flex items-center gap-4">

                    <Clock
                        size={24}
                        strokeWidth={2}
                        className="text-primary"
                        aria-hidden="true"
                    />

                    <div>
                        <p className="font-medium">
                            Session storage
                        </p>

                        <p className="text-sm text-muted">
                            Server-side BFF session
                        </p>
                    </div>

                </div>

            </div>
        </section>
    );
}

export default function AccountPage() {
    return (
        <Suspense
            fallback={
                <LoadingState message="Loading account..." />
            }
        >
            <AccountContent />
        </Suspense>
    );
}