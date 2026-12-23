import "server-only";

export function extractRealmRoles(
    claims: Record<string, unknown>
): string[] {
    const realmAccess = claims.realm_access;

    if (
        typeof realmAccess !== "object" ||
        realmAccess === null ||
        Array.isArray(realmAccess)
    ) {
        return [];
    }

    const roles = (
        realmAccess as Record<string, unknown>
    ).roles;

    if (
        !Array.isArray(roles) ||
        !roles.every(role => typeof role === "string")
    ) {
        return [];
    }

    return [...new Set<string>(roles)];
}

export function hasAdminRole(
    roles: readonly string[]
): boolean {
    return roles.includes("ADMIN");
}