ARG BASE_REGISTRY=docker.io/library
FROM ${BASE_REGISTRY}/node:22-alpine AS frontend
WORKDIR /frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM ${BASE_REGISTRY}/gradle:8.14.1-jdk21 AS build
WORKDIR /home/gradle/src
COPY --chown=gradle:gradle gradle gradle
COPY --chown=gradle:gradle gradlew build.gradle.kts gradle.properties settings.gradle.kts ./
COPY --chown=gradle:gradle gradle/libs.versions.toml gradle/
COPY --chown=gradle:gradle platform platform
COPY --chown=gradle:gradle security security
COPY --chown=gradle:gradle alert alert
COPY --chown=gradle:gradle audit audit
COPY --chown=gradle:gradle ai ai
COPY --chown=gradle:gradle notify notify
COPY --chown=gradle:gradle site site
COPY --chown=gradle:gradle learn learn
COPY --chown=gradle:gradle retail retail
COPY --chown=gradle:gradle invest invest
COPY --chown=gradle:gradle app app
COPY --chown=gradle:gradle tools tools
RUN rm -rf app/src/main/resources/static && mkdir -p app/src/main/resources/static
COPY --from=frontend /frontend/dist/ app/src/main/resources/static/
RUN --mount=type=cache,target=/home/gradle/.gradle gradle :app:bootJar --no-daemon

FROM ${BASE_REGISTRY}/eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /home/gradle/src/app/build/libs/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
