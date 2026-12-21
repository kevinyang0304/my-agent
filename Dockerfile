# ---- 构建阶段：在独立层完成依赖预热，避免每次改代码都重新下载 ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# 构建期走阿里云 Maven 镜像，否则国内 ECS 拉中央仓库依赖会大量超时
COPY deploy/maven/settings.xml /root/.m2/settings.xml

COPY pom.xml .
COPY agent-common/pom.xml agent-common/
COPY agent-domain/pom.xml agent-domain/
COPY agent-core/pom.xml agent-core/
COPY agent-infrastructure/pom.xml agent-infrastructure/
COPY agent-api/pom.xml agent-api/
COPY agent-bootstrap/pom.xml agent-bootstrap/
RUN mvn -B -q dependency:go-offline

COPY agent-common/src agent-common/src
COPY agent-domain/src agent-domain/src
COPY agent-core/src agent-core/src
COPY agent-infrastructure/src agent-infrastructure/src
COPY agent-api/src agent-api/src
COPY agent-bootstrap/src agent-bootstrap/src
RUN mvn -B -DskipTests package

# ---- 运行阶段 ----
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S -G app app
WORKDIR /app
COPY --from=build /build/agent-bootstrap/target/agent-bootstrap-*.jar app.jar
USER app
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD wget -q -O - http://127.0.0.1:8080/actuator/health || exit 1

# 容器内按可用内存的 70% 设堆，OOM 立即退出由编排重启，避免僵尸进程
ENTRYPOINT ["java", \
    "-XX:MaxRAMPercentage=70", \
    "-XX:+ExitOnOutOfMemoryError", \
    "-XX:+HeapDumpOnOutOfMemoryError", \
    "-XX:HeapDumpPath=/tmp", \
    "-Duser.timezone=Asia/Shanghai", \
    "-jar", "app.jar"]
