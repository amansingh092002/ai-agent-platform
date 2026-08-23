# Production Hardening Phase 5: backend container image.
#
# Java 21 specifically -- matches this project's actual configured target
# (pom.xml <java.version>21</java.version>), NOT whatever JDK happens to be installed on a
# given developer machine. Do not bump this without also bumping pom.xml.

# ---- Build stage ----
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace

# Leverages Docker layer caching: dependencies are re-downloaded only when the wrapper/POM
# actually change, not on every source-code edit.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -q dependency:go-offline

COPY src/ src/
RUN ./mvnw -q clean package -DskipTests

# ---- Run stage ----
FROM eclipse-temurin:21-jre-jammy AS run
WORKDIR /app

# Runs as a non-root user -- standard container hardening, not strictly required for Flyway/JPA
# to work but there is no reason for this process to run as root.
RUN useradd --system --create-home --shell /usr/sbin/nologin appuser
COPY --from=build /workspace/target/*.jar app.jar
RUN chown appuser:appuser app.jar
USER appuser

# All configuration is environment-driven (see application-prod.yaml) -- no secrets are baked
# into this image. SPRING_PROFILES_ACTIVE=prod must be set at run time (along with DB_URL,
# DB_USERNAME, DB_PASSWORD, AI_AGENT_PLATFORM_JWT_SECRET, APP_CORS_ALLOWED_ORIGINS,
# APP_FRONTEND_URL, SMTP_HOST, SMTP_USERNAME, SMTP_PASSWORD, SMTP_FROM_ADDRESS) or the
# application fails fast at startup rather than booting insecurely -- this is intentional.
EXPOSE 8089
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
