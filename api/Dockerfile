FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /build/target/vct-api.jar app.jar
USER 10001
ENTRYPOINT ["java", "-jar", "app.jar"]
