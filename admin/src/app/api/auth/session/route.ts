import { NextResponse } from "next/server";

import {
    getCurrentSession,
} from "@/lib/auth/session";

import {
    isAccessTokenUsable,
} from "@/lib/auth/session-store";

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

    return NextResponse.json(
        {
            authenticated,
            sessionEstablished: true,

            user: {
                username: session.username,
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