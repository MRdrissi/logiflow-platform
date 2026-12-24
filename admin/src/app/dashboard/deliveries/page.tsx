import { Suspense } from "react";
import { unstable_rethrow } from "next/navigation";

import { Package } from "lucide-react";

import {
    DeliveryTable,
} from "@/components/deliveries/delivery-table";

import {
    ErrorState,
} from "@/components/ui/error-state";

import {
    LoadingState,
} from "@/components/ui/loading-state";

import type {
    DeliveryPage,
} from "@/lib/api/deliveries";

import {
    listDeliveries,
} from "@/lib/api/delivery-queries";

import {
    failureMessages,
} from "@/lib/api/failure-messages";

import {
    GatewayError,
    type GatewayFailure,
} from "@/lib/api/gateway-client";

import {
    requireAdminSession,
} from "@/lib/auth/session";

async function loadDeliveries(): Promise<
    DeliveryPage | GatewayFailure
> {
    try {
        return await listDeliveries();

    } catch (error) {
        // Let Next.js handle redirects to the sign-in page.
        unstable_rethrow(error);

        if (error instanceof GatewayError) {
            return error.failure;
        }

        console.error("Unable to load the deliveries:", error);

        return "unavailable";
    }
}

async function DeliveryList() {
    const result = await loadDeliveries();

    if (typeof result === "string") {
        return (
            <ErrorState
                title="Unable to load deliveries"
                message={failureMessages[result]}
                retryPath="/dashboard/deliveries"
            />
        );
    }

    if (result.content.length === 0) {
        return (
            <div className="mt-12 flex flex-col
                            items-center text-center">

                <Package
                    size={64}
                    strokeWidth={2}
                    className="text-primary"
                    aria-hidden="true"
                />

                <p className="mt-4 text-muted">
                    No deliveries yet.
                </p>
            </div>
        );
    }

    return (
        <>
            <DeliveryTable deliveries={result.content} />

            <p className="mt-4 text-sm text-muted">
                {result.content.length} of{" "}
                {result.totalElements} deliveries
            </p>
        </>
    );
}

async function DeliveriesContent() {
    await requireAdminSession();

    return (
        <section data-full-width>
            <h1 className="page-title">
                Deliveries
            </h1>

            <Suspense
                fallback={
                    <LoadingState message="Loading deliveries..." />
                }
            >
                <DeliveryList />
            </Suspense>
        </section>
    );
}

export default function DeliveriesPage() {
    return (
        <Suspense fallback={<LoadingState />}>
            <DeliveriesContent />
        </Suspense>
    );
}
