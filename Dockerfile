# Build: the backend's jar together with its rules module (ADR-0016).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
RUN chmod +x gradlew && ./gradlew --no-daemon :backend:bootJar -x test \
 && cp $(ls src/backend/build/libs/*.jar | grep -v plain) /app.jar

# Run: only a JRE and the jar, tuned for a small instance.
FROM eclipse-temurin:21-jre
COPY --from=build /app.jar /app.jar
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -Xss512k -XX:TieredStopAtLevel=1"
EXPOSE 8080
CMD ["sh", "-c", "exec java -Dserver.port=${PORT:-8080} -jar /app.jar"]
