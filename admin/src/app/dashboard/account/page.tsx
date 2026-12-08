import { Suspense } from "react";

import {
    UserRound,
    ShieldCheck,
    Clock,
} from "lucide-react";

import {
    LoadingState,
} from "@/components/ui/loading-state";

import {
    requireAdminSession,
} from "@/lib/auth/session";

async function AccountContent() {
    const session = await requireAdminSession();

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
                            {session.username}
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

                        <p className="text-sm text-success">
                            Session active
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
                            Role
                        </p>

                        <p className="text-sm text-muted">
                            Administrator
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