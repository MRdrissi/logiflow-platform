# Stage 1: Build
FROM debian:bookworm-slim AS build

ARG FLUTTER_VERSION=3.47.6
ARG FLUTTER_SHA256=f1631b9c2c8b3529323db412b0d1beacf4a748f8783b0d7cf599a8fd5f461675

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates curl git libglu1-mesa unzip xz-utils \
    && rm -rf /var/lib/apt/lists/*

# Official Flutter SDK, verified against its published checksum.
RUN curl -fsSL --retry 3 -o /tmp/flutter.tar.xz \
        "https://storage.googleapis.com/flutter_infra_release/releases/stable/linux/flutter_linux_${FLUTTER_VERSION}-stable.tar.xz" \
    && echo "${FLUTTER_SHA256}  /tmp/flutter.tar.xz" | sha256sum -c - \
    && tar -xJf /tmp/flutter.tar.xz -C /opt --no-same-owner \
    && rm /tmp/flutter.tar.xz

ENV PATH="/opt/flutter/bin:${PATH}"

RUN flutter config --no-analytics \
    && flutter precache --web

WORKDIR /app

COPY pubspec.yaml pubspec.lock ./

RUN flutter pub get --enforce-lockfile

COPY . .

RUN flutter test --no-pub

# Public URLs compiled into the JavaScript bundle. Never pass secrets here.
ARG API_BASE_URL=http://localhost:6064
ARG OIDC_ISSUER=http://localhost:6061/realms/smartdelivery

RUN flutter build web --release --no-pub --no-web-resources-cdn \
        --dart-define=API_BASE_URL="${API_BASE_URL}" \
        --dart-define=OIDC_ISSUER="${OIDC_ISSUER}"

# Stage 2: Runtime (non-root Nginx)
FROM nginxinc/nginx-unprivileged:1.30-alpine

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/build/web /usr/share/nginx/html

EXPOSE 6062
