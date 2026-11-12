# Finwise — một image chạy cả backend (Spring Boot) và frontend (React build, phục vụ cùng domain).
# Cùng domain → không cần CORS, cookie refresh SameSite=Strict hoạt động bình thường.

# 1) Build frontend
FROM node:22-alpine AS web
WORKDIR /web
COPY finwise-frontend/frontend/package.json finwise-frontend/frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY finwise-frontend/frontend/ ./
ENV VITE_USE_MOCK=false \
    VITE_API_BASE_URL=/api/v1
RUN npm run build

# 2) Build backend, nhúng frontend vào classpath:/static
FROM maven:3.9-eclipse-temurin-21 AS api
WORKDIR /api
COPY finwise-backend/pom.xml ./
RUN mvn -q -B dependency:go-offline
COPY finwise-backend/src ./src
COPY --from=web /web/dist ./src/main/resources/static
RUN mvn -q -B -DskipTests package && cp target/*.jar /api/app.jar

# 3) Runtime
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=api /api/app.jar app.jar
# Gói Free của Render có 512 MB RAM
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+UseSerialGC -Xss512k -XX:TieredStopAtLevel=1" \
    SPRING_PROFILES_ACTIVE=postgres \
    STORAGE_DIR=/app/storage
EXPOSE 8080
CMD ["java", "-jar", "app.jar"]
