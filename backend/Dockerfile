FROM maven:3.10-amazoncorretto-27 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B package -DskipTests

FROM eclipse-temurin:27-jre-ubi10-minimal
RUN useradd --system --no-create-home inventory
USER inventory
COPY --from=build /app/target/inventory.jar /app/inventory.jar
EXPOSE 8080
# Exit when out of memory, so compose restarts the service instead of leaving it hung.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/inventory.jar"]
