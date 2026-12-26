FROM node:22-alpine AS ui
WORKDIR /ui
COPY frontend/ .
RUN npm install && npm run build

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY backend/ .
COPY --from=ui /ui/dist src/main/resources/static
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre
COPY --from=build /app/target/documind-0.1.0.jar /app.jar
ENV SERVER_ADDRESS=0.0.0.0 JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=70
CMD ["java","-jar","/app.jar"]
