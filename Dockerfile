FROM eclipse-temurin:25-jre
WORKDIR /opt/omcache
COPY dist/omcache-server.jar dist/omcache-cli.jar ./
USER 10001:10001
ENTRYPOINT ["java","-Xms32m","-Xmx384m","-jar","omcache-server.jar"]
