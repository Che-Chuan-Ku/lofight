# Single deployable: the Vite front end and the Spring Boot API in one image (one Render web service, one URL).
# Build context is the REPO ROOT (Dockerfile at games/vers/backend/Dockerfile) (render.yaml dockerContext: . / docker-compose build.context: ../../..);
# the root .dockerignore keeps .env*, node_modules, specs, tests and other non-build files out of the context.

# Stage 1: front end -> dist/index.html (single file). Node matches .node-version.
# Repo layout is kept under /web (game in /web/games/vers) so src/styles/site.css, src/site-chrome.js and
# scripts/build-pages.mjs find the shared site chrome at ../../shared/site-chrome/ (relative to games/vers).
FROM node:22.12.0-alpine AS web
WORKDIR /web/games/vers
COPY games/vers/package.json games/vers/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY shared/site-chrome/ /web/shared/site-chrome/
# Platform account client (src/lib/session.js imports ../../../../shared/account-client/account-client.js).
COPY shared/account-client/ /web/shared/account-client/
COPY games/vers/index.html games/vers/vite.config.js ./
COPY games/vers/src/ src/
# scripts/build-pages.mjs writes the D41 static pages (guide / bosses / faq / about / updates / privacy, robots.txt, sitemap.xml) into dist/
# and copies logo-sprite.png plus game-thumb-daywar.png from public/assets.
COPY games/vers/scripts/ scripts/
COPY games/vers/public/assets/logo-sprite.png games/vers/public/assets/game-thumb-daywar.png public/assets/
RUN npm run build

# Stage 2: Maven 3.9.9 + JDK 17 builds the Spring Boot fat jar (infrastructure.yml containerization).
# The image ships Maven itself, so the build no longer depends on the wrapper fetching the Maven tarball from Maven
# Central (a Render build failed exactly there on 2026-11-04); only the project dependencies are downloaded.
# Stage 2a: pom.xml with the project <version> pinned to a constant. Every release bumps that version, which used to
# invalidate the dependency layer below and re-download everything on each deploy; copying this normalised pom instead
# keeps the layer cached until a dependency really changes (BuildKit keys COPY --from on file content).
FROM maven:3.9.9-eclipse-temurin-17 AS pom
COPY games/vers/backend/pom.xml /pom.xml
RUN sed -i '/<artifactId>api<\/artifactId>/{n;s#<version>[^<]*</version>#<version>0-deps</version>#;}' /pom.xml \
    && grep -q '<version>0-deps</version>' /pom.xml
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY games/vers/backend/maven-settings.xml /root/.m2/settings.xml
COPY --from=pom /pom.xml ./pom.xml
# go-offline does not download every jar `package` resolves, and it does not store
# maven-metadata.xml, so a later offline build cannot re-resolve version ranges.
# pom.xml pins io.cucumber:messages; resolve pulls the remaining jars into this layer.
RUN mvn -B -q -Daether.connector.http.retryHandler.count=5 dependency:go-offline \
 && mvn -B -q -Daether.connector.http.retryHandler.count=5 dependency:resolve -DincludeScope=test
COPY games/vers/backend/pom.xml ./pom.xml
COPY games/vers/backend/src/main/ src/main/
# Tests run outside the image (Testcontainers + specs/ live outside this build).
RUN mvn -B -q -o package -Dmaven.test.skip=true || mvn -B -q package -Dmaven.test.skip=true

# Stage 3: JRE 17 runtime.
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd --system --uid 1001 app && mkdir -p /app/web /app/static/vers && chown app /app/static /app/static/vers
COPY --from=build /workspace/target/api-*.jar /app/app.jar
# Page template keeps the __GOOGLE_CLIENT_ID__ placeholder; docker-entrypoint.sh renders it into /app/static
# (served at /vers/ and /vers/index.html) with the runtime GOOGLE_CLIENT_ID. The rest of dist/ (D41 static pages,
# sitemap.xml, assets/) is copied as-is into /app/static/vers by the entrypoint. The root belongs to the platform service.
COPY --from=web /web/games/vers/dist/ /app/web/
# Entrypoint maps Render's DATABASE_URL / PORT onto the Spring settings (local compose passes DB_* directly).
COPY games/vers/backend/docker-entrypoint.sh /app/docker-entrypoint.sh
RUN chmod 755 /app/docker-entrypoint.sh
# Keep the heap inside small containers (Render free plan = 512 MB RAM).
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC" \
    SPRING_WEB_RESOURCES_STATIC_LOCATIONS="file:/app/static/"
USER app
# 8080 locally; on Render the app listens on $PORT (default 10000) via SERVER_PORT.
EXPOSE 8080
ENTRYPOINT ["/app/docker-entrypoint.sh"]
