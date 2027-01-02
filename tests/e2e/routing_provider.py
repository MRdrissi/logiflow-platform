"""Simulated openrouteservice, for the end-to-end test without a key.

Answers the two requests of LogiFlow with the straight-line distance
multiplied by 1.3, at 30 km/h.
"""
import json
import math

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


DIRECTIONS = "/openrouteservice/v2/directions/driving-car"
MATRIX = "/openrouteservice/v2/matrix/driving-car"

EARTH_RADIUS_METERS = 6_371_000
ROAD_FACTOR = 1.3
METERS_PER_SECOND = 30 / 3.6


def road_meters(start, end):
    """Positions are [longitude, latitude], like the real provider."""
    lon1, lat1, lon2, lat2 = map(math.radians, (*start, *end))
    half = (
        math.sin((lat2 - lat1) / 2) ** 2
        + math.cos(lat1) * math.cos(lat2) * math.sin((lon2 - lon1) / 2) ** 2
    )

    return round(
        2 * EARTH_RADIUS_METERS * math.asin(math.sqrt(half)) * ROAD_FACTOR, 1
    )


def polyline(places):
    """Straight lines, encoded like the real provider: latitude first."""
    encoded = ""
    previous = (0, 0)

    for longitude, latitude in places:
        current = (round(latitude * 1e5), round(longitude * 1e5))

        for new, old in zip(current, previous):
            value = (new - old) << 1
            value = ~value if new < old else value

            while value >= 0x20:
                encoded += chr((0x20 | (value & 0x1f)) + 63)
                value >>= 5

            encoded += chr(value + 63)

        previous = current

    return encoded


def answer(path, body):
    if path == DIRECTIONS:
        places = body["coordinates"]
        segments = [
            {"distance": meters, "duration": round(meters / METERS_PER_SECOND, 1)}
            for meters in map(road_meters, places, places[1:])
        ]

        return {"routes": [{
            "summary": {
                key: round(sum(segment[key] for segment in segments), 1)
                for key in ("distance", "duration")
            },
            "segments": segments,
            "geometry": polyline(places),
            "way_points": list(range(len(places))),
        }]}

    if path == MATRIX:
        distances = [
            [road_meters(start, end) for end in body["locations"]]
            for start in body["locations"]
        ]

        return {
            "distances": distances,
            "durations": [
                [round(meters / METERS_PER_SECOND, 1) for meters in row]
                for row in distances
            ],
        }

    return None


class Handler(BaseHTTPRequestHandler):

    # Java keeps its connections open.
    protocol_version = "HTTP/1.1"

    def read_body(self):
        if self.headers.get("Transfer-Encoding", "").lower() != "chunked":
            return self.rfile.read(int(self.headers["Content-Length"]))

        # Spring sends the body in chunks: a hexadecimal size, then the data.
        body = b""

        while size := int(self.rfile.readline().split(b";")[0], 16):
            body += self.rfile.read(size)
            self.rfile.readline()

        self.rfile.readline()

        return body

    def do_POST(self):
        result = answer(self.path, json.loads(self.read_body()))
        raw = json.dumps(result or {}).encode()

        self.send_response(200 if result else 404)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)


if __name__ == "__main__":
    ThreadingHTTPServer(("", 8080), Handler).serve_forever()
