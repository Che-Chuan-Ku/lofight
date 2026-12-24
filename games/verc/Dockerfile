# DAYWAR ver.C: static single-file game served by nginx under /verc/. It has no API of its own (it calls the shared
# game backend at /api/csg/v1). Build context is the REPO ROOT; the root .dockerignore allow-list limits the context.
# Repo layout is kept under /web so src/lib/session.js finds ../../../../shared/account-client/.
FROM node:22.12.0-alpine AS web
WORKDIR /web/games/verc
COPY games/verc/package.json games/verc/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY shared/account-client/ /web/shared/account-client/
COPY games/verc/index.html games/verc/vite.config.js ./
COPY games/verc/src/ src/
RUN npm run build

FROM nginx:alpine
COPY games/verc/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=web /web/games/verc/dist/ /usr/share/nginx/html/verc/
EXPOSE 8080
