# Imagen del Identity Service (usuario puro). Contenedor único: la app Spring Boot.
# La User Database (PostgreSQL) se asume externa a este contenedor.

# ---- Etapa de build: Maven + JDK 21 ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -q -DskipTests clean package

# ---- Etapa de runtime: JRE 21 (imagen ligera) ----
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S spring && adduser -S -G spring spring
COPY --from=build /app/target/identity-service-0.0.1-SNAPSHOT.jar app.jar
RUN chown spring:spring /app/app.jar
USER spring:spring
EXPOSE 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]