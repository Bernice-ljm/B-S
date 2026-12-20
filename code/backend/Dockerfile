FROM eclipse-temurin:21-jdk-alpine AS build

WORKDIR /workspace
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp dependency:go-offline
COPY docker/coursework-build-boundary.sh docker/coursework-build-boundary.sh
COPY src/ src/
RUN chmod +x docker/coursework-build-boundary.sh \
    && ./docker/coursework-build-boundary.sh input .
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp clean package -DskipTests
RUN ./docker/coursework-build-boundary.sh jar target

FROM eclipse-temurin:21-jre-alpine

RUN apk add --no-cache tesseract-ocr tesseract-ocr-data-chi_sim tesseract-ocr-data-eng poppler-utils \
    && addgroup -S approval && adduser -S approval -G approval \
    && mkdir -p /var/lib/approval/attachments \
    && chown -R approval:approval /var/lib/approval

WORKDIR /app
COPY --from=build --chown=approval:approval /workspace/target/*.jar app.jar

USER approval
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
