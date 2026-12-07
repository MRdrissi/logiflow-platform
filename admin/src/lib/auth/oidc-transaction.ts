import "server-only";

import { EncryptJWT, jwtDecrypt } from "jose";
import type { NextResponse } from "next/server";

import {
    getAuthConfig,
} from "@/lib/config/auth-config";

const TRANSACTION_TTL = 300;
const TRANSACTION_AUDIENCE = "logiflow-oidc";

export type OidcTransaction = {
    state: string;
    nonce: string;
    codeVerifier: string;
};

export function transactionCookieName(): string {
    return getAuthConfig().secureCookies
        ? "__Host-logiflow-oidc"
        : "logiflow-oidc";
}

export async function encryptTransaction(
    transaction: OidcTransaction
): Promise<string> {
    const { transactionKey } = getAuthConfig();

    return new EncryptJWT({ ...transaction })
        .setProtectedHeader({
            alg: "dir",
            enc: "A256GCM",
        })
        .setAudience(TRANSACTION_AUDIENCE)
        .setIssuedAt()
        .setExpirationTime("5m")
        .encrypt(transactionKey);
}

export async function decryptTransaction(
    value: string
): Promise<OidcTransaction> {
    const { transactionKey } = getAuthConfig();

    const { payload } = await jwtDecrypt(
        value,
        transactionKey,
        {
            audience: TRANSACTION_AUDIENCE,
            requiredClaims: ["iat", "exp"],
            keyManagementAlgorithms: ["dir"],
            contentEncryptionAlgorithms: ["A256GCM"],
        }
    );

    if (
        typeof payload.state !== "string" ||
        typeof payload.nonce !== "string" ||
        typeof payload.codeVerifier !== "string"
    ) {
        throw new Error("Invalid OIDC transaction");
    }

    return {
        state: payload.state,
        nonce: payload.nonce,
        codeVerifier: payload.codeVerifier,
    };
}

export function setTransactionCookie(
    response: NextResponse,
    value: string
): void {
    response.cookies.set(
        transactionCookieName(),
        value,
        {
            httpOnly: true,
            secure: getAuthConfig().secureCookies,
            sameSite: "lax",
            path: "/",
            maxAge: TRANSACTION_TTL,
        }
    );
}

export function clearTransactionCookie(
    response: NextResponse
): void {
    response.cookies.set(
        transactionCookieName(),
        "",
        {
            httpOnly: true,
            secure: getAuthConfig().secureCookies,
            sameSite: "lax",
            path: "/",
            maxAge: 0,
        }
    );
}