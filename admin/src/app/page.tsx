import { Suspense } from "react";
import { redirect } from "next/navigation";

import { CircleAlert, Truck, LogIn } from "lucide-react";

import {
    AuthLayout,
} from "@/components/auth/auth-layout";

import {
    authErrorMessage,
} from "@/lib/auth/auth-error";

import {
    resolveSession,
} from "@/lib/auth/session";

import {
    LoadingState,
} from "@/components/ui/loading-state";

import {
    hasAdminRole,
} from "@/lib/auth/role-guard";

type HomeProps = {
    searchParams: Promise<{
        error?: string | string[];
    }>;
};

async function HomeContent({ searchParams }: HomeProps) {
    const state = await resolveSession();

    if (state.status === "authenticated") {
        if (!hasAdminRole(state.session.roles)) {
            redirect("/access-denied");
        }

        redirect("/dashboard");
    }

    const { error } = await searchParams;
    const errorMessage = authErrorMessage(error);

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

                {errorMessage && (
                    <div
                        role="alert"
                        className="mt-8 flex w-full items-center gap-3
                                   rounded-xl border border-error p-4"
                    >
                        <CircleAlert
                            size={20}
                            strokeWidth={2}
                            className="shrink-0 text-error"
                            aria-hidden="true"
                        />

                        <p className="text-sm">
                            {errorMessage}
                        </p>
                    </div>
                )}

                <form
                    action="/api/auth/login"
                    method="post"
                    className="mt-8 w-full"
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

export default function Home({ searchParams }: HomeProps) {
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
            <HomeContent searchParams={searchParams} />
        </Suspense>
    );
}