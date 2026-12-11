# DAYWAR platform: nginx gateway + static platform pages in one image (one Render web service).
# Build context is the REPO ROOT (render.yaml dockerContext: .); the root .dockerignore allow-list limits the context.

# Stage 1: static site -> /build/platform/dist (zero dependencies, plain Node). Node matches games/vers/.node-version.
# Repo layout is kept under /build so build.mjs finds the shared chrome at ../../shared/site-chrome/.
FROM node:22.12.0-alpine AS site
WORKDIR /build
COPY shared/site-chrome/ shared/site-chrome/
COPY shared/account-client/ shared/account-client/
COPY platform/site/ platform/site/
ARG SITE_URL=https://daywar.net
ENV SITE_URL=$SITE_URL
RUN node platform/site/build.mjs

# Stage 2: nginx serves the pages and proxies game paths. docker-entrypoint.sh prepares env, then hands over to the
# official entrypoint, which renders /etc/nginx/templates/*.template.
FROM nginx:alpine
COPY --from=site /build/platform/dist/ /usr/share/nginx/html/
# login.html keeps the __GOOGLE_CLIENT_ID__ placeholder as a template; docker-entrypoint.sh renders it on every start.
RUN mv /usr/share/nginx/html/login.html /usr/share/nginx/login.html.template
COPY platform/nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY platform/nginx/snippets/ /etc/nginx/snippets/
COPY platform/docker-entrypoint.sh /platform-entrypoint.sh
EXPOSE 10000
ENTRYPOINT ["/platform-entrypoint.sh"]
CMD ["nginx", "-g", "daemon off;"]
