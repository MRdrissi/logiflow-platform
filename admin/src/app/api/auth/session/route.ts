import { NextResponse } from "next/server";

import {
    getCurrentSession,
} from "@/lib/auth/session";

import {
    isAccessTokenUsable,
} from "@/lib/auth/session-store";

import {
    hasAdminRole,
} from "@/lib/auth/role-guard";

export async function GET() {
    const session = await getCurrentSession();

    const headers = {
        "Cache-Control": "no-store",
    };

    if (!session) {
        return NextResponse.json(
            {
                authenticated: false,
                sessionEstablished: false,
            },
            {
                status: 401,
                headers,
            }
        );
    }

    const authenticated = isAccessTokenUsable(session);

    if (authenticated && !hasAdminRole(session.roles)) {
        return NextResponse.json(
            {
                authenticated: true,
                authorized: false,
            },
            {
                status: 403,
                headers,
            }
        );
    }

    return NextResponse.json(
        {
            authorized:
                authenticated && hasAdminRole(session.roles),
            sessionEstablished: true,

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
        {
            status: authenticated ? 200 : 401,
            headers,
        }
    );
}