import { LogOut, Truck } from "lucide-react";

import {
    SignOutForm,
} from "@/components/auth/sign-out-form";

export function Header() {
    return (
        <header className="border-b border-border bg-surface">
            <div className="mx-auto flex min-h-16 w-full
                            items-center justify-between
                            px-6">

                <div className="flex items-center gap-3">
                    <Truck
                        size={28}
                        strokeWidth={2}
                        className="text-primary"
                        aria-hidden="true"
                    />

                    <span className="text-xl font-semibold
                                     text-primary">
                        LogiFlow
                    </span>
                </div>

                <div className="flex items-center gap-4">
                    <span className="text-sm text-muted">
                        Administration
                    </span>

                    <SignOutForm
                        className="flex size-10 items-center
                                   justify-center rounded-full
                                   text-muted hover:bg-background"
                    >
                        <LogOut
                            size={24}
                            strokeWidth={2}
                            aria-hidden="true"
                        />

                        <span className="sr-only">
                            Sign out
                        </span>
                    </SignOutForm>
                </div>
            </div>
        </header>
    );
}