# Stage 1: build the application
FROM eclipse-temurin:25-jdk AS builder

WORKDIR /build

# Dependencies are resolved first, so this layer is only rebuilt when the pom changes
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw dependency:go-offline --no-transfer-progress

COPY src src
RUN ./mvnw package -DskipTests --no-transfer-progress

# Stage 2: run the application
FROM eclipse-temurin:25-jre AS runner

WORKDIR /app

# Unprivileged user, owner of the directory logback writes to
RUN useradd --system --no-create-home app && \
    mkdir logs && \
    chown app logs

COPY --from=builder /build/target/*.jar app.jar

USER app

EXPOSE 8081

ENTRYPOINT ["java", "-jar", "app.jar"]
