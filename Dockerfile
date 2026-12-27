FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/student-book-exchange-1.0.jar app.jar
ENV SPRING_PROFILES_ACTIVE=prod
USER 10001
ENTRYPOINT ["java","-Xmx250m","-XX:ActiveProcessorCount=2","-jar","app.jar"]
