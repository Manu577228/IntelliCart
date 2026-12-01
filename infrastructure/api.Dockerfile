FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY backend/pom.xml .
RUN mvn -B -DskipTests dependency:go-offline
COPY backend/src src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S intellicart && adduser -S -G intellicart intellicart
WORKDIR /app
COPY --from=build /app/target/intellicart-api-0.1.0-SNAPSHOT.jar app.jar
USER intellicart
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
