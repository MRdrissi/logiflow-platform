import "server-only";

import * as oidc from "openid-client";

import {
    getAuthConfig,
    toServerUrl,
} from "@/lib/config/auth-config";

export async function getOidcClient() {
    const auth = getAuthConfig();

    return oidc.discovery(
        auth.issuer,
        auth.clientId,
        auth.clientSecret,

        oidc.ClientSecretBasic(auth.clientSecret),

        {
            [oidc.customFetch]: (url, options) =>
                fetch(toServerUrl(url, auth), options as RequestInit),

            execute: auth.allowLocalHttp
                ? [
                    // Intentionally allowed for local HTTP development only.
                    oidc.allowInsecureRequests,
                    oidc.enableNonRepudiationChecks,
                ]
                : [
                    oidc.enableNonRepudiationChecks,
                ],
        }
    );
}