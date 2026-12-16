# ---- build ----
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json .npmrc ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build && rm -f dist/mockServiceWorker.js

# ---- serve ----
# Unprivileged nginx: runs as a non-root user and listens on 8080.
FROM nginxinc/nginx-unprivileged:1.31-alpine
# Take Alpine's security fixes released since the base image was built (a fixed CRITICAL fails the
# Trivy gate), then drop back to the image's unprivileged user.
USER root
RUN apk upgrade --no-cache
USER 101
# Where /api is proxied. The default matches the compose service name; override per environment.
ENV GATEWAY_URL=http://gateway:8080
COPY deploy/default.conf.template /etc/nginx/templates/default.conf.template
COPY deploy/security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s CMD wget -qO- http://127.0.0.1:8080/healthz || exit 1
