FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /app

# Tiny VPS friendly: keep Maven/JVM heap small (exit 137 = OOM kill)
ENV MAVEN_OPTS="-Xmx256m -Xms64m -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC"

COPY pom.xml .
RUN mvn -q -B -DskipTests dependency:go-offline

COPY src ./src
RUN mvn -q -B -DskipTests -T1C package \
    && rm -rf /root/.m2/repository/*/sources \
    && rm -rf /root/.m2/repository/*/javadoc

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN adduser -D -H appuser
USER appuser
COPY --from=build /app/target/job-queue-1.0.0.jar app.jar
EXPOSE 8080
# Cap runtime heap for 512MB hosts
ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=50.0 -Xms32m -XX:+UseSerialGC"
ENTRYPOINT ["java", "-jar", "app.jar"]
