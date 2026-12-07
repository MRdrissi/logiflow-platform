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

export function getAuthConfig() {
    const appUrl = new URL(requiredEnv("APP_URL"));
    const issuer = new URL(requiredEnv("OIDC_ISSUER"));

    if (appUrl.href !== `${appUrl.origin}/`) {
        throw new Error("APP_URL must be an origin");
    }

    const localDevelopment =
        process.env.NODE_ENV === "development" &&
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