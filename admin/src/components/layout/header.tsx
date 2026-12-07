import { Truck } from "lucide-react";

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

                <span className="text-sm text-muted">
                    Administration
                </span>
            </div>
        </header>
    );
}