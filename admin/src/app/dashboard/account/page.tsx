import {
    UserRound,
    ShieldCheck,
} from "lucide-react";

export default function AccountPage() {
    return (
        <section>
            <h1 className="page-title">
                Your account
            </h1>

            <div className="surface-card mt-6">

                <div className="flex items-center gap-4">
                    <UserRound
                        size={24}
                        strokeWidth={2}
                        className="text-primary"
                        aria-hidden="true"
                    />

                    <div>
                        <p className="font-medium">
                            Workspace
                        </p>

                        <p className="text-sm text-muted">
                            Administration
                        </p>
                    </div>
                </div>

                <hr className="my-4 border-border" />

                <div className="flex items-center gap-4">
                    <ShieldCheck
                        size={24}
                        strokeWidth={2}
                        className="text-primary"
                        aria-hidden="true"
                    />

                    <div>
                        <p className="font-medium">
                            Authentication
                        </p>

                        <p className="text-sm text-muted">
                            Not connected yet
                        </p>
                    </div>
                </div>

            </div>
        </section>
    );
}