# ─────────────────────────────────────────────────────────────
# FASE 11: Contenerización multi-stage
# Stage 1: Build con Maven con runtime de JDK
# Stage 2: Runtime minimal y seguro (JRE + usuario no root)
# ─────────────────────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml .
RUN mvn -q -DskipTests dependency:go-offline
COPY src src
RUN mvn -q -DskipTests clean package

FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app
RUN addgroup -S spring && adduser -S -G spring spring
COPY --from=builder /workspace/target/*.jar app.jar
RUN chown spring:spring /app/app.jar
USER spring:spring
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]