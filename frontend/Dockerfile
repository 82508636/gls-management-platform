# Build-time VITE_* values are public: they are embedded in browser assets.
# Supply real deployment-specific values; never pass credentials here.
FROM node:22-alpine AS build
WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY index.html vite.config.ts tsconfig.json tsconfig.app.json tsconfig.node.json ./
COPY src ./src

ARG VITE_GATEWAY_API_URL
ARG VITE_OIDC_AUTHORITY
ARG VITE_OIDC_CLIENT_ID

# Require explicit HTTPS endpoints; fail closed rather than building in local defaults.
RUN node -e '\
  for (const key of ["VITE_GATEWAY_API_URL", "VITE_OIDC_AUTHORITY"]) { \
    const value = process.env[key]; \
    if (!value || value !== value.trim()) throw Error(`${key} must be set explicitly`); \
    let url; try { url = new URL(value); } catch { throw Error(`${key} must be a valid absolute HTTPS URL`); } \
    const host = url.hostname.toLowerCase(); \
    if (url.protocol !== "https:" || url.username || url.password || url.search || url.hash || \
        host === "localhost" || host.endsWith(".localhost") || host === "[::1]" || host.startsWith("127.")) \
      throw Error(`${key} must be a non-local HTTPS URL without credentials, query, or fragment`); \
    if (key === "VITE_GATEWAY_API_URL" && !url.pathname.endsWith("/api")) \
      throw Error("VITE_GATEWAY_API_URL must end in /api without a trailing slash"); \
  } \
  if (!/^[A-Za-z0-9._-]{1,128}$/.test(process.env.VITE_OIDC_CLIENT_ID || "")) \
    throw Error("VITE_OIDC_CLIENT_ID must be set to a valid public client identifier");'

RUN npm run build

FROM nginxinc/nginx-unprivileged:1.27-alpine AS runtime
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 8080
