import { NextResponse } from "next/server";

import {
    resolveSession,
} from "@/lib/auth/session";

import {
    hasAdminRole,
} from "@/lib/auth/role-guard";

export async function GET() {
    const state = await resolveSession();

    const headers = {
        "Cache-Control": "no-store",
    };

    if (state.status !== "authenticated") {
        return NextResponse.json(
            {
                authenticated: false,
                reason: state.status,
            },
            {
                status: {
                    anonymous: 401,
                    expired: 401,
                    forbidden: 403,
                    unavailable: 503,
                }[state.status],
                headers,
            }
        );
    }

    const { session } = state;

    return NextResponse.json(
        {
            authenticated: true,
            authorized: hasAdminRole(session.roles),

            user: {
                username: session.username,
                roles: session.roles,
            },

            accessTokenExpiresAt:
                new Date(
                    session.accessTokenExpiresAt
                ).toISOString(),

            sessionExpiresAt:
                new Date(
                    session.expiresAt
                ).toISOString(),
        },
        { headers }
    );
}
