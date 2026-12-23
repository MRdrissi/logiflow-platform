import "server-only";

function requiredEnv(name: string): string {
    const value = process.env[name]?.trim();

    if (!value) {
        throw new Error(`Missing environment variable: ${name}`);
    }

    return value;
}

function isLoopback(url: URL): boolean {
    return ["localhost", "127.0.0.1", "[::1]"]
        .includes(url.hostname);
}

function internalOrigin(allowHttp: boolean): string | null {
    const value = process.env.OIDC_INTERNAL_URL?.trim();

    if (!value) {
        return null;
    }

    const url = new URL(value);

    if (url.href !== `${url.origin}/`) {
        throw new Error("OIDC_INTERNAL_URL must be an origin");
    }

    if (
        url.protocol !== "https:" &&
        !(allowHttp && url.protocol === "http:")
    ) {
        throw new Error("HTTPS is required outside local development");
    }

    return url.origin;
}

export function getAuthConfig() {
    const appUrl = new URL(requiredEnv("APP_URL"));
    const issuer = new URL(requiredEnv("OIDC_ISSUER"));

    if (appUrl.href !== `${appUrl.origin}/`) {
        throw new Error("APP_URL must be an origin");
    }

    // ALLOW_LOCAL_HTTP supports the production image on a local machine.
    const localDevelopment =
        (process.env.NODE_ENV === "development" ||
            process.env.ALLOW_LOCAL_HTTP === "true") &&
        isLoopback(appUrl) &&
        isLoopback(issuer);

    if (
        (appUrl.protocol !== "https:" ||
            issuer.protocol !== "https:") &&
        !(
            localDevelopment &&
            appUrl.protocol === "http:" &&
            issuer.protocol === "http:"
        )
    ) {
        throw new Error("HTTPS is required outside local development");
    }

    const transactionKey = Buffer.from(
        requiredEnv("OIDC_TRANSACTION_SECRET"),
        "base64url"
    );

    if (transactionKey.length !== 32) {
        throw new Error(
            "OIDC_TRANSACTION_SECRET must contain 32 bytes"
        );
    }

    return {
        appUrl,
        issuer,
        internalOrigin: internalOrigin(localDevelopment),
        clientId: requiredEnv("OIDC_CLIENT_ID"),
        clientSecret: requiredEnv("OIDC_CLIENT_SECRET"),

        redirectUri: new URL(
            "/api/auth/callback/keycloak",
            appUrl
        ).href,

        secureCookies: appUrl.protocol === "https:",
        allowLocalHttp: localDevelopment &&
            issuer.protocol === "http:",

        transactionKey,
    };
}

/**
 * Returns the address used by the server to reach a Keycloak endpoint.
 *
 * Inside Docker, the public issuer address is not reachable.
 */
export function toServerUrl(
    url: string,
    auth: Pick<
        ReturnType<typeof getAuthConfig>,
        "issuer" | "internalOrigin"
    >
): string {
    const target = new URL(url);

    return auth.internalOrigin &&
        target.origin === auth.issuer.origin
        ? `${auth.internalOrigin}${target.pathname}${target.search}`
        : url;
}
