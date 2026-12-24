import { Suspense } from "react";
import { unstable_rethrow } from "next/navigation";

import {
    UserRound,
    ShieldCheck,
    Clock,
    BadgeCheck,
    CircleAlert,
    LogOut,
    RefreshCw,
} from "lucide-react";

import {
    SignOutForm,
} from "@/components/auth/sign-out-form";

import {
    LoadingState,
} from "@/components/ui/loading-state";

import {
    requireAdminSession,
} from "@/lib/auth/session";

import {
    fetchForAdmin,
} from "@/lib/api/bff";

import {
    GatewayError,
    type GatewayFailure,
} from "@/lib/api/gateway-client";

import {
    parseProfile,
    PROFILE_PATH,
    type UserProfile,
} from "@/lib/api/profile";

const failureMessages: Record<GatewayFailure, string> = {
    network:
        "Unable to reach the server. Please try again.",
    unauthorized:
        "Your session could not be verified. Please sign in again.",
    forbidden:
        "Access denied. Your account cannot access this information.",
    invalid:
        "The request is invalid. Please try again.",
    "not-found":
        "The requested information was not found.",
    unavailable:
        "Service temporarily unavailable. Please try again later.",
};

async function loadProfile(): Promise<
    UserProfile | GatewayFailure
> {
    try {
        return await fetchForAdmin(
            PROFILE_PATH,
            parseProfile
        );

    } catch (error) {
        // Let Next.js handle redirects to the sign-in page.
        unstable_rethrow(error);

        if (error instanceof GatewayError) {
            return error.failure;
        }

        console.error("Unable to call the API Gateway:", error);

        return "unavailable";
    }
}

async function VerifiedIdentity() {
    const result = await loadProfile();

    if (typeof result === "string") {
        return (
            <div
                role="alert"
                className="surface-card mt-6 flex flex-col
                           items-center text-center"
            >
                <CircleAlert
                    size={40}
                    strokeWidth={2}
                    className="text-error"
                    aria-hidden="true"
                />

                <p className="mt-4 font-medium">
                    Unable to verify your identity
                </p>

                <p className="mt-2 text-sm text-muted">
                    {failureMessages[result]}
                </p>

                <form
                    action="/dashboard/account"
                    method="get"
                    className="mt-6 w-full"
                >
                    <button
                        type="submit"
                        className="outlined-button w-full"
                    >
                        <RefreshCw
                            size={20}
                            strokeWidth={2}
                            aria-hidden="true"
                        />

                        Try again
                    </button>
                </form>
            </div>
        );
    }

    return (
        <div className="surface-card mt-6 flex items-center gap-4">

            <BadgeCheck
                size={24}
                strokeWidth={2}
                className="text-success"
                aria-hidden="true"
            />

            <div>
                <p className="font-medium">
                    Identity verified
                </p>

                <p className="text-sm text-muted">
                    {result.username}
                </p>

                <p className="text-sm text-muted">
                    Verified roles:{" "}
                    {result.roles.join(", ") || "none"}
                </p>
            </div>

        </div>
    );
}

async function AccountContent() {
    const session = await requireAdminSession();

    return (
        <section>
            <h1 className="page-title">
                Your account
            </h1>

            <Suspense
                fallback={
                    <LoadingState
                        message="Verifying your identity..."
                    />
                }
            >
                <VerifiedIdentity />
            </Suspense>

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

            <div className="mt-6">
                <SignOutForm className="primary-button w-full">
                    <LogOut
                        size={20}
                        strokeWidth={2}
                        aria-hidden="true"
                    />

                    Sign out
                </SignOutForm>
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