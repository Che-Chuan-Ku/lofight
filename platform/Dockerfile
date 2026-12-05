# DAYWAR platform: nginx gateway + static platform pages in one image (one Render web service).
# Build context is the REPO ROOT (render.yaml dockerContext: .); the root .dockerignore allow-list limits the context.

# Stage 1: static site -> /build/dist (zero dependencies, plain Node). Node matches games/vers/.node-version.
FROM node:22.12.0-alpine AS site
WORKDIR /build
COPY platform/site/ site/
ARG SITE_URL=https://daywar.net
ENV SITE_URL=$SITE_URL
RUN node site/build.mjs

# Stage 2: nginx serves the pages and proxies game paths. docker-entrypoint.sh prepares env, then hands over to the
# official entrypoint, which renders /etc/nginx/templates/*.template.
FROM nginx:alpine
COPY --from=site /build/dist/ /usr/share/nginx/html/
COPY platform/nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY platform/nginx/snippets/ /etc/nginx/snippets/
COPY platform/docker-entrypoint.sh /platform-entrypoint.sh
EXPOSE 10000
ENTRYPOINT ["/platform-entrypoint.sh"]
CMD ["nginx", "-g", "daemon off;"]
