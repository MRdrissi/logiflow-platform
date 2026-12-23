import "server-only";

export const PROFILE_PATH = "/api/me";

export type UserProfile = {
    subject: string;
    username: string;
    roles: string[];
};

export function parseProfile(
    body: unknown
): UserProfile | null {
    if (typeof body !== "object" || body === null) {
        return null;
    }

    const { subject, username, roles } =
        body as Record<string, unknown>;

    if (
        typeof subject !== "string" ||
        typeof username !== "string" ||
        !Array.isArray(roles) ||
        !roles.every(role => typeof role === "string")
    ) {
        return null;
    }

    return { subject, username, roles };
}
