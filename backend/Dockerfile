FROM node:24-alpine AS frontend
WORKDIR /app
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21-alpine AS backend
WORKDIR /build
COPY backend/pom.xml ./
RUN mvn -B dependency:go-offline
COPY backend/src ./src
COPY --from=frontend /app/dist/wso/browser /frontend/dist/wso/browser
RUN mvn -B -Pwith-ui verify

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S -g 10001 wso && adduser -S -D -H -u 10001 -G wso wso \
    && mkdir -p /app/data && chown 10001:10001 /app/data
COPY --from=backend /build/target/wso-automation-0.1.0.jar ./app.jar
USER 10001:10001
ENV PORT=8090
EXPOSE 8090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
