FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:17-jre-jammy
ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update \
    && apt-get install -y --no-install-recommends mariadb-server mariadb-client curl procps \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY --from=build /build/target/seta-java-1.0.0.jar app.jar
COPY deploy/seed.sql seed.sql
COPY deploy/entrypoint.sh entrypoint.sh
RUN sed -i 's/\r$//' entrypoint.sh && chmod +x entrypoint.sh \
    && mkdir -p /run/mysqld /var/lib/mysql \
    && chown -R mysql:mysql /run/mysqld /var/lib/mysql

EXPOSE 8080
ENTRYPOINT ["./entrypoint.sh"]