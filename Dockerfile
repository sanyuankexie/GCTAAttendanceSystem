FROM eclipse-temurin:21-jdk AS builder

WORKDIR /workspace

COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
RUN sed -i 's/\r$//' ./gradlew && chmod +x ./gradlew

COPY src ./src
RUN ./gradlew bootJar --no-daemon -x test

FROM eclipse-temurin:21-jre-alpine

RUN apk add --no-cache tzdata \
    && addgroup -S app \
    && adduser -S app -G app \
    && mkdir -p /app/logs \
    && chown -R app:app /app

ENV TZ=Asia/Shanghai

WORKDIR /app

COPY --from=builder --chown=app:app /workspace/build/libs/attendance.jar /app/attendance.jar

USER app

EXPOSE 8088

ENTRYPOINT ["java", "-jar", "/app/attendance.jar"]
