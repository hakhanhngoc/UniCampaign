# ===== Build stage ===== (adapt từ BOC Dockerfile)
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace

# Cache deps trước
COPY pom.xml ./
COPY .mvn .mvn
COPY mvnw ./
# unicampaign-hive-shaded chỉ có pom (đóng gói lại hive-jdbc) — không có src
COPY unicampaign-hive-shaded/pom.xml unicampaign-hive-shaded/
COPY unicampaign-domain/pom.xml unicampaign-domain/
COPY unicampaign-infra/pom.xml unicampaign-infra/
COPY unicampaign-api/pom.xml unicampaign-api/
COPY unicampaign-web/pom.xml unicampaign-web/
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline -DskipTests

# Build
COPY lombok.config ./
COPY unicampaign-domain/src unicampaign-domain/src
COPY unicampaign-infra/src  unicampaign-infra/src
COPY unicampaign-api/src    unicampaign-api/src
COPY unicampaign-web/src    unicampaign-web/src
RUN ./mvnw -B -q clean package -DskipTests

# ===== Runtime stage =====
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S unicampaign && adduser -S unicampaign -G unicampaign
USER unicampaign

COPY --from=build /workspace/unicampaign-web/target/unicampaign-web.jar /app/unicampaign-web.jar

# uat/prod mặc định 8080 (override SERVER_PORT)
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
  CMD wget --no-verbose --tries=1 --spider http://localhost:8080/api/actuator/health/liveness || exit 1

ENTRYPOINT ["java", "-jar", "/app/unicampaign-web.jar"]
