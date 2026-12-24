import "server-only";

import { unstable_rethrow } from "next/navigation";

import {
    GatewayError,
    type GatewayFailure,
} from "@/lib/api/gateway-client";

/** Returns the failure instead of throwing, so that a page can show it. */
export async function loadOrFailure<T extends object>(
    request: Promise<T>
): Promise<T | GatewayFailure> {
    try {
        return await request;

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
