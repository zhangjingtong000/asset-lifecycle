# 固定资产全生命周期管理系统 — 单 jar 镜像
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY server/target/asset-management-1.0.0.jar app.jar
ENV TZ=Asia/Shanghai
EXPOSE 8080
VOLUME ["/app/data"]
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
