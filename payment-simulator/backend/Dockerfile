# Giai đoạn biên dịch: tạo JAR bằng Maven và Java 21.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
# Giữ thư viện đã tải qua các lần build, kể cả khi mạng ngắt làm build thất bại.
RUN --mount=type=cache,id=acq-maven-repository,target=/root/.m2/repository,sharing=locked mvn -B -DskipTests package

# Giai đoạn chạy: chỉ mang JAR vào image.
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/acq-simulator-0.1.0-SNAPSHOT.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","app.jar"]
