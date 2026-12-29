import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  /* config options here */
  output: "standalone",
  cacheComponents: true,
  partialPrefetching: true,
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
  // Sign-in only works on localhost, the address registered in Keycloak.
  // Docker Desktop opens 127.0.0.1. The health check does not ask for HTML.
  redirects: async () => [
    {
      source: "/:path*",
      has: [
        { type: "host", value: "127.0.0.1" },
        { type: "header", key: "accept", value: ".*text/html.*" },
      ],
      destination: "http://localhost:6063/:path*",
      permanent: false,
    },
  ],
};

export default nextConfig;
