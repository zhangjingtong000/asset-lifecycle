# 固定资产全生命周期管理系统 — 多阶段构建：前端打包 → maven 编译 → JRE 运行
# 干净 clone 下直接 `docker compose up --build` 即可，无需本地装 Node、Maven 或先手工打 jar。
FROM node:20-alpine AS web
WORKDIR /web
COPY web/package.json web/package-lock.json ./
RUN npm ci
COPY web/ ./
RUN npm run build

FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY server/pom.xml ./
# 先单独拉依赖：pom 不变时复用这一层缓存
RUN mvn -B -q dependency:go-offline
COPY server/src ./src
# 前端产物随 jar 同源发布；仓库不提交 static/，由这里的 web 阶段生成
COPY --from=web /web/dist ./src/main/resources/static
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /build/target/asset-management-1.0.0.jar app.jar
ENV TZ=Asia/Shanghai
EXPOSE 8080
VOLUME ["/app/data"]
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
