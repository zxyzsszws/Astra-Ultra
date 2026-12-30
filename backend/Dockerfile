# Build the application JAR on the host first (backend/): mvn -B -DskipTests package
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app
COPY astra-app/target/astra-app-*.jar app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
