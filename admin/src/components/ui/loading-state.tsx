import { LoaderCircle } from "lucide-react";

export function LoadingState({
  message = "Loading...",
}: {
  message?: string;
}) {
    return (
        <div
            role="status"
            className="flex min-h-64 flex-col
                       items-center justify-center gap-4"
        >
            <LoaderCircle
                size={40}
                strokeWidth={2}
                className="text-primary motion-safe:animate-spin"
                aria-hidden="true"
            />

            <p className="text-sm text-muted">
                {message}
            </p>
        </div>
    );
}