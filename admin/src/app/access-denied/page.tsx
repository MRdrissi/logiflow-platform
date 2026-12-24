import {
    ShieldX,
    ArrowLeft,
} from "lucide-react";

import {
    AuthLayout,
} from "@/components/auth/auth-layout";

export default function AccessDeniedPage() {
    return (
        <AuthLayout>
            <div className="flex flex-col items-center text-center">

                <ShieldX
                    size={96}
                    strokeWidth={2}
                    className="text-error"
                    aria-hidden="true"
                />

                <h1 className="page-title mt-6">
                    Access denied
                </h1>

                <p className="mt-4 text-muted">
                    You do not have permission to access
                    the administration portal.
                </p>

                <p className="mt-3 text-sm text-muted">
                    An administrator account is required.
                </p>

                <form
                    action="/api/auth/login?switchAccount=1"
                    method="post"
                    className="mt-8 w-full"
                >
                    <button
                        type="submit"
                        className="primary-button w-full"
                    >
                        <ArrowLeft
                            size={20}
                            strokeWidth={2}
                            aria-hidden="true"
                        />

                        Return to sign in
                    </button>
                </form>

            </div>
        </AuthLayout>
    );
}