# DAYWAR platform account service (Spring Boot, JDBC, PostgreSQL database "account").
# Build context is the REPO ROOT (docker build -f platform/account/Dockerfile .); the root .dockerignore allow-list
# keeps platform/account/src/test, dev/ (the public development key) and target/ out of the context.

# Stage 1: Maven 3.9.9 + JDK 17 builds the fat jar. Dependencies sit in their own layer, keyed on pom.xml only.
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace
# Same Maven Central mirror as games/vers/backend (avoids HTTP 429 from repo.maven.apache.org on shared build hosts).
COPY platform/account/maven-settings.xml /root/.m2/settings.xml
COPY platform/account/pom.xml ./pom.xml
RUN mvn -B -q -Daether.connector.http.retryHandler.count=5 dependency:go-offline
COPY platform/account/src/main/ src/main/
RUN mvn -B -q -o package -Dmaven.test.skip=true || mvn -B -q package -Dmaven.test.skip=true

# Stage 2: JRE 17 runtime, non-root.
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd --system --uid 1001 app
COPY --from=build /workspace/target/account.jar /app/app.jar
# Small heap: the service holds two tables and in-memory rate-limit counters. Override with JAVA_OPTS.
ENV JAVA_OPTS="-Xmx192m -Xss512k -XX:MaxMetaspaceSize=96m -XX:ReservedCodeCacheSize=32m -XX:+UseSerialGC"
USER app
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=6 \
  CMD curl -fsS http://127.0.0.1:8080/api/acct/v1/health > /dev/null || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
