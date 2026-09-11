# ─────────────────────────────────────────────────────────────
# FASE 11: Contenerización multi-stage
# Stage 1: Build con Maven con runtime de JDK
# Stage 2: Runtime minimal y seguro (JRE + usuario no root)
# ─────────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jre-noble AS builder
WORKDIR /workspace
COPY mvnw .
COPY .mvn .mvn
COPY pom.xml .
RUN ./mvnw dependency:go-offline -B
COPY src src
RUN ./mvnw clean package -DskipTests

FROM eclipse-temurin:21-jre-noble AS runtime
WORKDIR /app
RUN useradd -r -s /sbin/nologin spring
COPY --from=builder /workspace/target/*.jar app.jar
RUN chown -R spring:spring /app
USER spring:spring
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]