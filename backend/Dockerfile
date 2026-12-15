FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre-alpine
# Pick up Alpine security fixes published after the base image was built.
RUN apk upgrade --no-cache && addgroup -S nimbus && adduser -S -G nimbus nimbus
WORKDIR /app
COPY --from=build --chown=nimbus:nimbus /build/target/nimbus-api.jar ./app.jar
USER nimbus
EXPOSE 8181
ENTRYPOINT ["java","-XX:MaxRAMPercentage=75","-jar","/app/app.jar"]
