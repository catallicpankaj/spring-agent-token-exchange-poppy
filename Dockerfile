# syntax=docker/dockerfile:1

# One image holds every jar. compose.yaml picks which one to start.
FROM eclipse-temurin:25-jdk AS source
WORKDIR /src
COPY . .

FROM source AS build
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp -T 4 -DskipTests package
RUN mkdir /app && for m in auth-server transactions-service payments-service agent-host demo; do \
      cp $m/target/$m-*.jar /app/$m.jar; done

# Runs all the tests: docker build --target test --progress=plain .
FROM source AS test
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp -T 4 verify

FROM eclipse-temurin:25-jre AS runtime
WORKDIR /app
COPY --from=build /app .
USER 1000
ENTRYPOINT ["java", "-Xmx256m", "-XX:TieredStopAtLevel=1", "-jar"]
