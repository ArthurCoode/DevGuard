# syntax=docker/dockerfile:1
# Imagem da API DevGuard. Build:  docker build -t devguard-api ./backend

# ---------- 1) Compila (imagem grande, com JDK e Maven) ----------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /app

# Dependências primeiro: enquanto o pom.xml não muda, o Docker reaproveita esta camada
# e o build seguinte não baixa nada de novo.
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -ntp dependency:go-offline

COPY src src
# Os testes rodam no CI (com Testcontainers); aqui só empacota.
RUN ./mvnw -B -ntp -DskipTests package \
 && cp target/*.jar app.jar \
 && java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

# ---------- 2) Executa (só a JRE, sem compilador nem código-fonte) ----------
FROM eclipse-temurin:25-jre
WORKDIR /app

# Nunca rodar como root: se alguém explorar a aplicação, não ganha o container.
RUN groupadd --system devguard && useradd --system --gid devguard --uid 10001 devguard

# Camadas na ordem do que muda menos para o que muda mais: num deploy comum só a última é nova.
COPY --from=build /app/extracted/dependencies/ ./
COPY --from=build /app/extracted/spring-boot-loader/ ./
COPY --from=build /app/extracted/snapshot-dependencies/ ./
COPY --from=build /app/extracted/application/ ./

USER devguard
ENV SPRING_PROFILES_ACTIVE=prod \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
# 8090 = API (pública, atrás do proxy). 8091 = health e métricas (só rede interna).
EXPOSE 8090 8091
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
