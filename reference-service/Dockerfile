# The image of the reference service. The build context is the root of the repository, see compose.yaml.
FROM eclipse-temurin:21.0.13.1_2-jdk@sha256:a23dfdaf46f0fed2a5332565fe504fc02cfe0149ca68f6a58722ab96020cf68d AS build
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    sh gradlew :reference-service:app:installApp --no-daemon --no-configuration-cache

FROM eclipse-temurin:21.0.13.1_2-jre-alpine@sha256:5d7689f47d670aca766b9503a70bccc2d73b4eb9221ae8f714ae958313c4ce70
COPY --from=build /src/reference-service/app/build/image/lib /app/lib
USER 10001:10001
# Published ports reach the container's own address, not its loopback.
ENV HTTP_HOST=0.0.0.0
EXPOSE 8080
# Exec form: Java is process 1 and gets the SIGTERM that runs the shutdown hook.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-cp", "/app/lib/*", "io.github.mrlarkyy.http4k.openapi.reference.app.MainKt"]
