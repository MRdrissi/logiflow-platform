"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";

import {
    House,
    Package,
    Truck,
    UserRound,
} from "lucide-react";

const destinations = [
    {
        label: "Home",
        href: "/dashboard",
        icon: House,
    },
    {
        label: "Deliveries",
        href: "/dashboard/deliveries",
        icon: Package,
    },
    {
        label: "Drivers",
        href: "/dashboard/drivers",
        icon: Truck,
    },
    {
        label: "Account",
        href: "/dashboard/account",
        icon: UserRound,
    },
];

export function Navigation() {
    const pathname = usePathname();

    return (
        <nav
            aria-label="Dashboard navigation"
            className="border-t border-border bg-surface"
        >
            <div className="mx-auto grid min-h-20
                            max-w-[var(--workspace-width)]
                            grid-cols-4">

                {destinations.map((destination) => {
                    const selected =
                        destination.href === "/dashboard"
                            ? pathname === destination.href
                            : pathname === destination.href ||
                            pathname.startsWith(
                                `${destination.href}/`
                            );

                    const Icon = destination.icon;

                    return (
                        <Link
                            key={destination.href}
                            href={destination.href}
                            aria-current={
                                selected ? "page" : undefined
                            }
                            className={`flex flex-col items-center
                                        justify-center gap-1 py-2
                                ${selected
                                ? "text-primary"
                                : "text-muted"
                            }`}
                        >
                            <span
                                className={`flex h-8 w-16
                                            items-center
                                            justify-center
                                            rounded-full
                                    ${selected
                                    ? "bg-primary-container"
                                    : "hover:bg-background"
                                }`}
                            >
                                <Icon
                                    size={24}
                                    strokeWidth={2}
                                    aria-hidden="true"
                                />
                            </span>

                            <span className="text-xs font-medium">
                                {destination.label}
                            </span>
                        </Link>
                    );
                })}
            </div>
        </nav>
    );
}