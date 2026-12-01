FROM eclipse-temurin:21-jdk-jammy AS build

WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl unzip \
    && rm -rf /var/lib/apt/lists/*

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./

RUN chmod +x mvnw

RUN ./mvnw -B dependency:go-offline

COPY src/ src/

RUN ./mvnw -B clean package -DskipTests


FROM eclipse-temurin:21-jre-jammy AS runtime

WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

RUN groupadd --system pacto \
    && useradd --system --gid pacto pacto

COPY --from=build --chown=pacto:pacto \
    /app/target/pacto-api-0.0.1-SNAPSHOT.jar \
    /app/app.jar

USER pacto

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]