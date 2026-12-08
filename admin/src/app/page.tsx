import { Suspense } from "react";
import { redirect } from "next/navigation";

import { Truck, LogIn } from "lucide-react";

import {
    AuthLayout,
} from "@/components/auth/auth-layout";

import {
    getAuthenticatedSession,
} from "@/lib/auth/session";

import {
    LoadingState,
} from "@/components/ui/loading-state";

import {
    hasAdminRole,
} from "@/lib/auth/role-guard";

async function HomeContent() {
    const session = await getAuthenticatedSession();

    if (session) {
        if (!hasAdminRole(session.roles)) {
            redirect("/access-denied");
        }

        redirect("/dashboard");
    }

    return (
        <AuthLayout>
            <div className="flex flex-col items-center">

                <Truck
                    size={96}
                    strokeWidth={2}
                    className="text-primary"
                    aria-hidden="true"
                />

                <h1 className="page-title mt-6 text-center">
                    LogiFlow
                </h1>

                <p className="mt-3 text-center text-muted">
                    Smart delivery management
                </p>

                <p className="mt-2 text-sm text-muted">
                    Administration Portal
                </p>

                <form
                    action="/api/auth/login"
                    method="post"
                    className="mt-10 w-full"
                >
                    <button
                        type="submit"
                        className="primary-button w-full"
                    >
                        <LogIn
                            size={20}
                            strokeWidth={2}
                            aria-hidden="true"
                        />

                        Sign in
                    </button>
                </form>

                <p className="mt-6 text-center
                              text-xs text-muted">
                    Secured by LogiFlow Identity
                </p>

            </div>
        </AuthLayout>
    );
}

export default function Home() {
    return (
        <Suspense
            fallback={
                <AuthLayout>
                    <LoadingState
                        message="Restoring your session..."
                    />
                </AuthLayout>
            }
        >
            <HomeContent />
        </Suspense>
    );
}