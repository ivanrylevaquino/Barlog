# BarLog API (Spring Boot) for Render's free web service (512 MB RAM). See docs/DEPLOYMENT.md.

FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q package -DskipTests && cp target/barlog-back-*.jar /app.jar

FROM eclipse-temurin:17-jre
RUN useradd --system --uid 10001 barlog
WORKDIR /app
COPY --from=build /app.jar app.jar
USER barlog
# Sized for 512 MB: capped heap/metaspace/code cache, serial GC, C1-only JIT (faster start, less memory).
ENV JAVA_TOOL_OPTIONS="-Xmx240m -Xss512k -XX:MaxMetaspaceSize=150m -XX:ReservedCodeCacheSize=40m -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
# Render sets PORT; application.properties binds server.port to it.
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
