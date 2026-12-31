import Link from "next/link";
import { Suspense } from "react";

import { Package } from "lucide-react";

import {
    requireAdminSession,
} from "@/lib/auth/session";

import {
    DelayedReturns,
} from "@/components/deliveries/delayed-returns";

import {
    UnassignedDeliveries,
} from "@/components/deliveries/unassigned-deliveries";

import {
    LoadingState,
} from "@/components/ui/loading-state";

async function DashboardHomeContent() {
    await requireAdminSession();

    return (
        <section>
            <h1 className="page-title">
                Admin Dashboard
            </h1>

            <p className="mt-2 text-muted">
                Manage and monitor delivery operations.
            </p>

            <Suspense
                fallback={<LoadingState message="Loading alerts..." />}
            >
                <UnassignedDeliveries />
                <DelayedReturns />
            </Suspense>

            <div className="surface-card mt-8">
                <Package
                    size={40}
                    strokeWidth={2}
                    className="text-primary"
                    aria-hidden="true"
                />

                <h2 className="section-title mt-4">
                    Delivery management
                </h2>

                <p className="mt-2 text-muted">
                    View the administration delivery workspace.
                </p>

                <Link
                    href="/dashboard/deliveries"
                    className="primary-button mt-6 w-full"
                >
                    Open deliveries
                </Link>
            </div>
        </section>
    );
}

export default function DashboardHomePage() {
    return (
        <Suspense fallback={<LoadingState />}>
            <DashboardHomeContent />
        </Suspense>
    );
}