import { Package } from "lucide-react";
import { Suspense } from "react";

import {
    requireAdminSession,
} from "@/lib/auth/session";

import {
    LoadingState,
} from "@/components/ui/loading-state";

async function DeliveriesContent() {
    await requireAdminSession();

    return (
        <section>
            <h1 className="page-title">
                Delivery management
            </h1>

            <div className="mt-12 flex flex-col
                            items-center text-center">

                <Package
                    size={64}
                    strokeWidth={2}
                    className="text-primary"
                    aria-hidden="true"
                />

                <p className="mt-4 text-muted">
                    Delivery services are not connected yet.
                </p>
            </div>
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