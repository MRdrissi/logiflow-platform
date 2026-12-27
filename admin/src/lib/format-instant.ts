// The server may run in UTC: always display the local time of Morocco.
const INSTANT_FORMAT = new Intl.DateTimeFormat("en-GB", {
    day: "2-digit",
    month: "short",
    year: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    timeZone: "Africa/Casablanca",
});

export function formatInstant(instant: string): string {
    return INSTANT_FORMAT.format(new Date(instant));
}
