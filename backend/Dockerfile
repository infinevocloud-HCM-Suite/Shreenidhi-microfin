# Multi-stage production image for Shreenidhi Microfinance API (Java 21, non-root, IST, App Insights 3.x)
FROM eclipse-temurin:21-jdk-noble@sha256:a6f73619f3c753f282c0c407c5b9b97ca0885745153883fe9aa3aa1c0ee5b22b AS builder

ARG AI_AGENT_VERSION=3.7.10
ARG AI_AGENT_SHA256=93a70c8f5d364c7e777f6c4d1b235dba91aef8448bd3fa94359f1d7f3e2eb0ec

WORKDIR /build

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -q -B dependency:go-offline

COPY src ./src
RUN ./mvnw -q -B -DskipTests package \
    && java -Djarmode=tools -jar target/microfin-*.jar extract --layers --launcher --destination extracted \
    && if [ -n "$(ls -A extracted/snapshot-dependencies 2>/dev/null)" ]; then cp -a extracted/snapshot-dependencies/. extracted/dependencies/; fi

RUN curl -fsSL "https://github.com/microsoft/ApplicationInsights-Java/releases/download/${AI_AGENT_VERSION}/applicationinsights-agent-${AI_AGENT_VERSION}.jar" -o /tmp/agent.jar \
    && echo "${AI_AGENT_SHA256}  /tmp/agent.jar" | sha256sum -c -

FROM eclipse-temurin:21-jre-noble@sha256:d8c4be3c3bfbb003cf84ce7ad32dd73533cee8f21bd8a0a1f9a38eaddcdfd443

RUN apt-get update \
    && apt-get install -y --no-install-recommends tzdata \
    && ln -snf /usr/share/zoneinfo/Asia/Kolkata /etc/localtime \
    && echo "Asia/Kolkata" > /etc/timezone \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 app \
    && useradd --uid 10001 --gid 10001 --shell /usr/sbin/nologin --create-home app

WORKDIR /app

COPY --from=builder /tmp/agent.jar /opt/appinsights/agent.jar
COPY appinsights/applicationinsights.json /opt/appinsights/applicationinsights.json
COPY --from=builder /build/extracted/dependencies/ ./
COPY --from=builder /build/extracted/spring-boot-loader/ ./
COPY --from=builder /build/extracted/application/ ./

RUN chmod -R a+rX /opt/appinsights /app

ENV TZ=Asia/Kolkata \
    APPLICATIONINSIGHTS_CONFIGURATION_FILE=/opt/appinsights/applicationinsights.json

USER 10001:10001
EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-Duser.timezone=Asia/Kolkata", "-javaagent:/opt/appinsights/agent.jar", "org.springframework.boot.loader.launch.JarLauncher"]
