# 构建阶段：使用 Maven 编译并打包
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app

# 先复制 pom.xml，复用依赖下载缓存
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

# 再复制源码并打包，跳过测试执行
COPY src ./src
RUN mvn -B -q clean package -DskipTests

# 运行阶段：仅保留 JRE 与构建产物
FROM eclipse-temurin:17-jre
WORKDIR /app

COPY --from=build /app/target/datagate-0.1.0.jar /app/app.jar
RUN mkdir -p /app/data

# H2 文件库落在 /app/data，通过命名卷持久化
VOLUME ["/app/data"]

# 允许通过 JAVA_OPTS 追加 JVM 参数
ENV JAVA_OPTS=""

EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
