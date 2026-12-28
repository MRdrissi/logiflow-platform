import { CircleAlert, RefreshCw } from "lucide-react";

export function ErrorState({
  title,
  message,
  retryPath,
  retryParams = [],
}: {
  title: string;
  message: string;
  retryPath: string;
  /** A GET form drops the query string of its path: list it here. */
  retryParams?: [name: string, value: string][];
}) {
    return (
        <div
            role="alert"
            className="surface-card mx-auto mt-6 flex w-full
                       max-w-[var(--workspace-width)] flex-col
                       items-center text-center"
        >
            <CircleAlert
                size={40}
                strokeWidth={2}
                className="text-error"
                aria-hidden="true"
            />

            <p className="mt-4 font-medium">
                {title}
            </p>

            <p className="mt-2 text-sm text-muted">
                {message}
            </p>

            <form
                action={retryPath}
                method="get"
                className="mt-6 w-full"
            >
                {retryParams.map(([name, value]) => (
                    <input
                        key={`${name}-${value}`}
                        type="hidden"
                        name={name}
                        value={value}
                    />
                ))}

                <button
                    type="submit"
                    className="outlined-button w-full"
                >
                    <RefreshCw
                        size={20}
                        strokeWidth={2}
                        aria-hidden="true"
                    />

                    Try again
                </button>
            </form>
        </div>
    );
}
